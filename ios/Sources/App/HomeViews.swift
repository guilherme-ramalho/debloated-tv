import SwiftUI
import PhotosUI
import UniformTypeIdentifiers

struct TVHomeView: View {
    @ObservedObject var model: RemoteModel
    @EnvironmentObject private var settings: AppSettings
    @EnvironmentObject private var editor: HomeEditor
    @EnvironmentObject private var status: TVSetupStatus
    @State private var checkMessage = ""
    @State private var importLayout = false
    @State private var addingProfile = false
    @State private var profileName = ""
    private var wallpaperName: LocalizedStringKey {
        if let bundled = BundledWallpaper.with(id: settings.layout.wallpaper) { return LocalizedStringKey(bundled.name) }
        switch settings.layout.wallpaper { case "quiet-night": return "Quiet night"; case "aurora": return "Aurora"; case "dusk": return "Dusk"; default: return "Photo" }
    }
    var body: some View {
        NavigationStack {
            QuietPage {
                QuietHeading(title: "TV") { EmptyView() }
                if model.kind != .androidTV && model.hasSavedPairing {
                    // TV setup and Purio's Home are Android TV features; say so plainly for Roku, LG and Samsung.
                    QuietCard {
                        VStack(alignment: .leading, spacing: 8) {
                            Label { Text(verbatim: "\(model.tvName) · \(model.kind.label)") } icon: { Image(systemName: "tv") }.font(.system(size: 15, weight: .semibold))
                            Text("TV setup and Purio's Home screen work on Android TV and Google TV. On this TV, Purio is the remote: keys, apps, typing, widgets and quick actions.")
                                .font(.system(size: 13)).foregroundStyle(QuietTheme.muted).fixedSize(horizontal: false, vertical: true)
                            // Roku, LG and Samsung remotes are new in 1.3 and not yet tried on every model: ask for reports.
                            Text("The remote for this TV is in beta. If a button doesn't work, tell us your TV's model and we'll fix it.")
                                .font(.system(size: 13)).foregroundStyle(QuietTheme.muted).fixedSize(horizontal: false, vertical: true)
                            Link("Report a problem", destination: URL(string: "https://github.com/guilherme-ramalho/debloated-tv/issues/new?title=Remote%20for%20my%20TV")!)
                                .font(.system(size: 13, weight: .medium)).foregroundStyle(QuietTheme.cyan).frame(minHeight: 44)
                        }.padding(14)
                    }.accessibilityIdentifier("brandTVNotice")
                } else if info.homeInstalled {
                    if editor.keepWatching?.allowed == false {
                        QuietCaption(text: "Keep watching needs the latest Home screen. Update Home screen to turn it on.")
                    }
                    NavigationLink { TVSetupManageView(host: model.host) } label: { TVSetupStrip(info: info) }.buttonStyle(.plain)
                    if homeUpdateAvailable {
                        NavigationLink { HomeUpdateView(host: model.host) { editor.connect(model: model, force: true) } } label: { HomeUpdateCard() }
                            .buttonStyle(.plain)
                    }
                    editorContent
                } else if info.supported == false {
                    TVSetupUnsupportedCard(info: info) { status.openSetup = true }
                } else {
                    TVSetupHeroCard(info: info, start: { status.openSetup = true }, check: model.ready ? checkTV : nil, checkMessage: checkMessage)
                    QuietSectionTitle(title: "After setup, edit your TV's Home here")
                    HomePreview(layout: settings.layout).opacity(0.5).allowsHitTesting(false)
                    QuietCaption(text: "Dock, apps, wallpaper and profiles unlock once the new Home screen is on the TV.")
                    if editor.busy { QuietCaption(text: editor.message) }
                }
            }.toolbar(.hidden, for: .navigationBar)
                .navigationDestination(isPresented: $status.openSetup) { DebloatSetupView(host: model.host) }
                .alert("New profile", isPresented: $addingProfile) {
                    TextField("Profile name", text: $profileName)
                    Button("Cancel", role: .cancel) { profileName = "" }
                    Button("Create") { settings.addProfile(profileName); profileName = "" }
                }
                .confirmationDialog("Replace this profile’s draft with the TV layout?", isPresented: $importLayout) {
                    Button("Load TV layout") {
                        guard let snapshot = editor.snapshot else { return }
                        do {
                            _ = try settings.backup(name: "Before loading TV layout")
                            var layout = snapshot.layout
                            if HomeLayout.validPhoto(layout.wallpaper) {
                                guard let data = snapshot.wallpaperJPEG else { throw RemoteFailure.message("The TV did not include its wallpaper. Refresh before loading this layout.") }
                                layout.wallpaper = try settings.importPhoto(data)
                            }
                            settings.editLayout(.matchesTV) { $0 = layout }
                        } catch { settings.notice = error.localizedDescription }
                    }
                }
        }
    }

    private var info: TVSetupInfo { status.info(model.host) }
    /// Known only once TV Home answered: its snapshot says which build it runs.
    private var homeUpdateAvailable: Bool {
        guard let snapshot = editor.snapshot else { return false }
        return LauncherVersion.updateAvailable(tv: LauncherVersion.onTV(snapshot), bundled: HomeUpdateFlow.bundledVersion)
    }

    /// Presses Home on the TV and reads which Home answers. Ours flips the tab to the editor (TVRemoteApp watches the
    /// app in front); a stock launcher means this TV isn't set up yet.
    private func checkTV() {
        checkMessage = String(localized: "Checking…")
        model.tap(.home)
        Task {
            try? await Task.sleep(for: .seconds(3))
            if status.info(model.host).homeInstalled { checkMessage = ""; return }
            let shown = model.foregroundPackage
            if !shown.isEmpty && shown != TVSetupStatus.homePackage {
                checkMessage = String(localized: "This TV still has its original Home screen, so it isn't set up yet.")
                return
            }
            // The TV didn't report a change (it may already have been on Home): ask our Home screen directly.
            editor.connect(model: model, force: true)
            try? await Task.sleep(for: .seconds(8))
            checkMessage = status.info(model.host).homeInstalled ? ""
                : String(localized: "The TV didn't say which Home it shows. Try again with the TV on.")
        }
    }

    /// The Home editor, shown once the new Home screen is on the TV.
    @ViewBuilder private var editorContent: some View {
                HStack {
                    Menu {
                        ForEach(settings.value.profiles) { profile in
                            Button { settings.selectProfile(profile.id) } label: {
                                if settings.profile.id == profile.id { Label(profile.name, systemImage: "checkmark") } else { Text(profile.name) }
                            }
                        }
                    } label: {
                        HStack(spacing: 12) { Text(settings.profile.name); Image(systemName: "chevron.down").font(.caption) }
                            .font(.system(size: 14, weight: .medium)).foregroundStyle(.white).padding(.horizontal, 12).frame(minHeight: 44)
                            .background(Color(red: 29/255, green: 45/255, blue: 70/255), in: RoundedRectangle(cornerRadius: 12))
                            .overlay(RoundedRectangle(cornerRadius: 12).stroke(QuietTheme.edge, lineWidth: 1))
                    }.accessibilityLabel("Launcher profile").accessibilityValue(settings.profile.name)
                    Spacer()
                    Button("New profile", systemImage: "plus") { addingProfile = true }.font(.system(size: 13)).foregroundStyle(QuietTheme.cyan).frame(minHeight: 44)
                }
                HomePreview(layout: settings.layout)
                QuietCard {
                    HStack {
                        Text("Dock icons").font(.system(size: 14, weight: .medium)); Spacer()
                        QuietCounter(label: "dock icons", value: settings.layoutBinding(\.dockCount), range: 1...7)
                    }.padding(13).frame(minHeight: 61)
                }
                QuietCard {
                    NavigationLink { WallpaperView() } label: { QuietRow(title: "Wallpaper", symbol: "photo", value: wallpaperName) }
                    Divider().overlay(QuietTheme.edge)
                    if let home = editor.snapshot?.home, home.supports("looks") {
                        NavigationLink { LookView() } label: { QuietRow(title: Text("Look"), detail: home.lookChoices.count > 4 ? Text("From Cinema to Noir") : Text("Cinema, Calm, Glass or Gallery"), symbol: "sparkles", value: Text(LookView.name(home.look ?? "cinema"))) }
                            .accessibilityIdentifier("lookRow")
                        Divider().overlay(QuietTheme.edge)
                    }
                    if let home = editor.snapshot?.home, home.supports("weather") {
                        WeatherRow(home: home)
                        Divider().overlay(QuietTheme.edge)
                    }
                    if let home = editor.snapshot?.home, home.supports("keepWatchingRow") {
                        KeepWatchingRowSetting(home: home)
                        Divider().overlay(QuietTheme.edge)
                    }
                    NavigationLink { HomeAppsView() } label: { QuietRow(title: "Apps & order", detail: "Reorder, hide or uninstall", symbol: "square.grid.2x2") }
                    Divider().overlay(QuietTheme.edge)
                    NavigationLink { ProfilesView() } label: { QuietRow(title: "Profiles", detail: "Save a layout for each person", symbol: "person.2") }
                }.buttonStyle(.plain)
                LayoutApplyStatus()
                QuietCard(spacing: 12) {
                    EditorConnectionView(model: model).padding(14)
                    if editor.ready {
                        Button("Refresh installed apps", systemImage: "arrow.clockwise") { Task { do { try await editor.refresh() } catch { settings.notice = error.localizedDescription } } }.padding(.horizontal, 14)
                        Button("Load current TV layout", systemImage: "arrow.down.doc") { importLayout = true }.padding([.horizontal, .bottom], 14)
                    }
                }
    }
}

/// TV Home connects by itself when Home is in front on the TV. With an app or input on screen it asks first, because
/// opening the editor can pause what's playing. No Pair or Connect step (docs/launcher-editor-contract.md).
struct EditorConnectionView: View {
    @ObservedObject var model: RemoteModel
    @EnvironmentObject private var editor: HomeEditor
    private var tvState: String { "\(model.ready)|\(model.powerOn.map { $0 ? "on" : "off" } ?? "?")|\(model.foregroundPackage)" }
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label(editor.ready ? "Connected to TV Home" : (editor.busy ? "Connecting to TV Home…" : "TV Home"),
                  systemImage: editor.ready ? "checkmark.shield" : "tv")
            Text(editor.message).font(.footnote).foregroundStyle(.secondary)
            if editor.waitingFor != nil {
                Button("Connect now", systemImage: "link") { editor.connect(model: model, force: true) }.buttonStyle(QuietPrimaryStyle())
            } else if !editor.ready && !editor.busy && model.ready && model.powerOn != false {
                Button("Try again", systemImage: "arrow.clockwise") { editor.connect(model: model, force: true) }.buttonStyle(QuietSecondaryStyle())
            }
            if !model.ready { Text("TV unavailable. Local drafts remain editable.").font(.caption).foregroundStyle(.secondary) }
        }
        .onAppear { editor.autoConnect(model: model) }
        .task(id: tvState) { editor.autoConnect(model: model) }
    }
}

/// Where the Home draft stands against the TV. Edits apply by themselves (HomeEditor.layoutChanged); Apply appears
/// only for a profile switch, a restored backup, or an apply that failed.
struct LayoutApplyStatus: View {
    @EnvironmentObject private var settings: AppSettings
    @EnvironmentObject private var editor: HomeEditor
    var body: some View {
        if editor.applying {
            Label("Applying to TV…", systemImage: "arrow.triangle.2.circlepath").font(.system(size: 13)).foregroundStyle(QuietTheme.muted)
        } else if editor.unapplied {
            if editor.ready {
                Button("Apply to TV", systemImage: "checkmark") { Task { await editor.applyDraft(settings) } }.buttonStyle(QuietPrimaryStyle())
                QuietCaption(text: "This draft isn't on the TV yet.")
            } else {
                QuietCaption(text: "Not on the TV yet. Open this tab with the TV on.")
            }
        } else {
            QuietCaption(text: "Changes apply to the TV automatically.")
        }
    }
}

struct HomePreview: View {
    let layout: HomeLayout
    @EnvironmentObject private var settings: AppSettings
    var body: some View {
        ZStack {
            WallpaperSurface(id: layout.wallpaper)
            VStack(alignment: .leading) {
                HStack {
                    Text(Date(), style: .time).font(.system(size: 13, weight: .medium))
                    Spacer()
                    Text(settings.profile.name).font(.system(size: 12))
                }.foregroundStyle(.white).shadow(radius: 3)
                Spacer()
                HStack(spacing: 6) {
                    ForEach(layout.dock, id: \.self) { id in
                        StreamingLogo(app: settings.app(id))
                            .frame(maxWidth: .infinity).frame(height: 18).padding(.vertical, 5).padding(.horizontal, 5)
                            .background(StreamingBrand.color(id), in: RoundedRectangle(cornerRadius: 7))
                    }
                }
            }.padding(.horizontal, 15).padding(.vertical, 15)
        }.aspectRatio(16 / 9, contentMode: .fit).clipShape(RoundedRectangle(cornerRadius: 14))
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(Color(red: 5/255, green: 11/255, blue: 20/255), lineWidth: 5))
            .accessibilityElement(children: .ignore).accessibilityLabel("TV Home preview with \(layout.dock.count) dock apps")
    }
}

struct WallpaperSurface: View {
    let id: String
    @EnvironmentObject private var settings: AppSettings
    private var colors: [Color] {
        switch id {
        case "aurora": return [Color(red: 0.03, green: 0.17, blue: 0.24), Color(red: 0.15, green: 0.48, blue: 0.47), Color(red: 0.65, green: 0.62, blue: 0.48)]
        case "dusk": return [Color(red: 0.15, green: 0.19, blue: 0.33), Color(red: 0.53, green: 0.35, blue: 0.47), Color(red: 0.83, green: 0.61, blue: 0.5)]
        default: return [Color(red: 0.04, green: 0.09, blue: 0.2), Color(red: 0.14, green: 0.27, blue: 0.42), Color(red: 0.32, green: 0.39, blue: 0.55)]
        }
    }
    var body: some View {
        GeometryReader { geometry in
            if let url = settings.photoURL(id), let image = UIImage(contentsOfFile: url.path) {
                Image(uiImage: image).resizable().scaledToFill().frame(width: geometry.size.width, height: geometry.size.height).clipped()
            } else { LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing) }
        }
    }
}

struct WallpaperView: View {
    @EnvironmentObject private var settings: AppSettings
    @EnvironmentObject private var editor: HomeEditor
    @State private var photo: PhotosPickerItem?
    @State private var loading = false
    @State private var framing: FramingPhoto?
    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                HomePreview(layout: settings.layout)
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                    ForEach([("quiet-night", "Quiet night"), ("aurora", "Aurora"), ("dusk", "Dusk")], id: \.0) { id, name in
                        Button { settings.editLayout { $0.wallpaper = id } } label: {
                            ZStack(alignment: .bottomLeading) {
                                WallpaperSurface(id: id)
                                HStack { Text(name); Spacer(); if settings.layout.wallpaper == id { Image(systemName: "checkmark.circle.fill") } }.padding(12)
                            }.frame(height: 110).clipShape(RoundedRectangle(cornerRadius: 17))
                        }.buttonStyle(RemotePressStyle())
                    }
                    PhotosPicker(selection: $photo, matching: .images) { Label(loading ? "Preparing…" : "Choose a photo", systemImage: "photo.badge.plus").frame(maxWidth: .infinity, minHeight: 110) }
                        .background(.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 17)).disabled(loading)
                }
                VStack(alignment: .leading, spacing: 10) {
                    Text("Pictures").font(.system(size: 15, weight: .semibold))
                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                        ForEach(BundledWallpaper.all) { wallpaper in
                            Button {
                                do { _ = try settings.useBundled(wallpaper) } catch { settings.notice = error.localizedDescription }
                            } label: {
                                ZStack(alignment: .bottomLeading) {
                                    BundledThumbnail(wallpaper: wallpaper)
                                    LinearGradient(colors: [.clear, .black.opacity(0.55)], startPoint: .center, endPoint: .bottom)
                                    HStack {
                                        Text(LocalizedStringKey(wallpaper.name)).lineLimit(1)
                                        Spacer()
                                        if settings.layout.wallpaper == wallpaper.id { Image(systemName: "checkmark.circle.fill") }
                                    }.foregroundStyle(.white).padding(12)
                                }.frame(height: 110).clipShape(RoundedRectangle(cornerRadius: 17))
                            }.buttonStyle(RemotePressStyle()).accessibilityIdentifier("bundledWallpaper-\(wallpaper.file)")
                        }
                    }
                    Text("Pictures by \(BundledWallpaper.all.map(\.credit).joined(separator: ", ")), on Unsplash.")
                        .font(.caption2).foregroundStyle(.secondary)
                }
                if HomeLayout.validPhoto(settings.layout.wallpaper), BundledWallpaper.with(id: settings.layout.wallpaper) == nil {
                    Button("Adjust photo framing", systemImage: "crop") {
                        if let image = settings.framingSource(settings.layout.wallpaper) { framing = FramingPhoto(image: image) }
                    }.buttonStyle(QuietSecondaryStyle())
                }
                LayoutApplyStatus()
                Text("Presets are drawn by the TV and use no picture memory. Photos are sent at 1280×720.").font(.footnote).foregroundStyle(.secondary)
            }.padding(20)
        }.background(Color("LaunchBackground")).navigationTitle("Wallpaper")
            .onChange(of: photo) { _, item in
                guard let item else { return }; loading = true
                Task {
                    defer { loading = false; photo = nil }
                    do {
                        guard let data = try await item.loadTransferable(type: Data.self) else { throw RemoteFailure.message("Could not load this photo") }
                        framing = FramingPhoto(image: try AppSettings.framingImage(data))
                    } catch { settings.notice = error.localizedDescription }
                }
            }
            .fullScreenCover(item: $framing) { item in
                WallpaperFramingView(image: item.image) { crop in
                    do {
                        let id = try settings.saveFramedPhoto(item.image, crop: crop)
                        settings.editLayout { $0.wallpaper = id }
                        framing = nil
                    } catch { settings.notice = error.localizedDescription }
                } cancel: { framing = nil }
            }
    }
}

/// A bundled picture's small copy, decoded once when it first shows.
struct BundledThumbnail: View {
    let wallpaper: BundledWallpaper
    @State private var image: UIImage?
    var body: some View {
        GeometryReader { geometry in
            if let image {
                Image(uiImage: image).resizable().scaledToFill().frame(width: geometry.size.width, height: geometry.size.height).clipped()
            } else { Color.white.opacity(0.05) }
        }
        .task { if image == nil { image = AppSettings.bundledThumbnail(wallpaper) } }
        .accessibilityHidden(true)
    }
}

struct FramingPhoto: Identifiable {
    let id = UUID()
    let image: UIImage
}

/// Drag and pinch a photo inside the TV's 16:9 frame. The dock and clock are sketched on top, so it's clear what
/// the tiles will cover. Hands back the visible part as a rect in the image's pixels.
struct WallpaperFramingView: View {
    let image: UIImage
    let done: (CGRect) -> Void
    let cancel: () -> Void
    @State private var zoom: CGFloat = 1
    @State private var settledZoom: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var settledOffset: CGSize = .zero
    @State private var frameWidth: CGFloat = 1

    private var pixelSize: CGSize { CGSize(width: image.size.width * image.scale, height: image.size.height * image.scale) }
    /// Points per image pixel when the photo just covers the frame, times the zoom.
    private func pointsPerPixel(_ width: CGFloat) -> CGFloat {
        let fill = max(width / pixelSize.width, width * 9 / 16 / pixelSize.height)
        return fill * zoom
    }
    private func clamped(_ proposed: CGSize, width: CGFloat) -> CGSize {
        let k = pointsPerPixel(width)
        let maxX = max(0, (pixelSize.width * k - width) / 2), maxY = max(0, (pixelSize.height * k - width * 9 / 16) / 2)
        return CGSize(width: min(maxX, max(-maxX, proposed.width)), height: min(maxY, max(-maxY, proposed.height)))
    }
    private var crop: CGRect {
        let k = pointsPerPixel(frameWidth)
        let size = CGSize(width: frameWidth / k, height: frameWidth * 9 / 16 / k)
        let center = CGPoint(x: pixelSize.width / 2 - offset.width / k, y: pixelSize.height / 2 - offset.height / k)
        return CGRect(x: center.x - size.width / 2, y: center.y - size.height / 2, width: size.width, height: size.height)
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                Text("Drag to move and pinch to zoom. The tiles show what the dock will cover.")
                    .font(.footnote).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading)
                GeometryReader { geometry in
                    let width = geometry.size.width
                    let k = pointsPerPixel(width)
                    ZStack {
                        Image(uiImage: image).resizable().interpolation(.medium)
                            .frame(width: pixelSize.width * k, height: pixelSize.height * k)
                            .offset(offset)
                        FramingGuide()
                    }
                    .frame(width: width, height: width * 9 / 16).clipped()
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(.white.opacity(0.35), lineWidth: 1))
                    .contentShape(Rectangle())
                    .gesture(DragGesture()
                        .onChanged { value in
                            offset = clamped(CGSize(width: settledOffset.width + value.translation.width, height: settledOffset.height + value.translation.height), width: width)
                        }
                        .onEnded { _ in settledOffset = offset })
                    .simultaneousGesture(MagnificationGesture()
                        .onChanged { value in zoom = min(4, max(1, settledZoom * value)); offset = clamped(offset, width: width) }
                        .onEnded { _ in settledZoom = zoom; settledOffset = offset })
                    .onAppear { frameWidth = width }
                    .onChange(of: width) { _, new in frameWidth = new; offset = clamped(offset, width: new); settledOffset = offset }
                }
                .aspectRatio(16 / 9, contentMode: .fit)
                Button("Reset framing", systemImage: "arrow.counterclockwise") {
                    withAnimation(.easeOut(duration: 0.2)) { zoom = 1; settledZoom = 1; offset = .zero; settledOffset = .zero }
                }.font(.footnote).foregroundStyle(QuietTheme.cyan)
                Spacer()
                Button("Use photo", systemImage: "checkmark") { done(crop) }.buttonStyle(QuietPrimaryStyle())
            }
            .padding(20).background(Color("LaunchBackground")).navigationTitle("Frame wallpaper").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", action: cancel) } }
        }.preferredColorScheme(.dark)
    }
}

/// A light sketch of Home over the photo: the clock corner and the dock row.
private struct FramingGuide: View {
    var body: some View {
        GeometryReader { g in
            VStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 3).fill(.white.opacity(0.55)).frame(width: g.size.width * 0.12, height: g.size.height * 0.05)
                Spacer()
                HStack(spacing: g.size.width * 0.012) {
                    ForEach(0..<5, id: \.self) { _ in
                        RoundedRectangle(cornerRadius: 4).fill(.white.opacity(0.22))
                            .overlay(RoundedRectangle(cornerRadius: 4).stroke(.white.opacity(0.35), lineWidth: 0.5))
                            .frame(height: g.size.height * 0.16)
                    }
                }
            }.padding(g.size.width * 0.04)
        }.allowsHitTesting(false)
    }
}

struct HomeAppsView: View {
    @EnvironmentObject private var settings: AppSettings
    @EnvironmentObject private var editor: HomeEditor
    @State private var selected: RemoteApp?
    var body: some View {
        List {
                Group {
            Section("Order") {
                ForEach(settings.layout.order, id: \.self) { id in
                    if let app = settings.app(id) {
                        Button { selected = app } label: {
                            HStack {
                                AppBadge(app: app)
                                VStack(alignment: .leading) { Text(app.name); Text(settings.layout.dock.contains(id) ? "In TV dock" : "Not in dock").font(.caption).foregroundStyle(.secondary) }
                                Spacer(); Image(systemName: "ellipsis").foregroundStyle(.secondary)
                            }
                        }
                    }
                }.onMove { from, to in settings.editLayout { $0.order.move(fromOffsets: from, toOffset: to) } }
            }
            let extra = settings.value.apps.filter { !settings.layout.order.contains($0.id) }
            if !extra.isEmpty {
                Section("More apps") { ForEach(extra) { app in Button("Add " + app.name, systemImage: "plus") { settings.editLayout { $0.order.append(app.id) } } } }
            }
            Section { Text("Use Edit to reorder. Hiding changes the Home layout only; uninstalling requires a connected TV and confirmation on its screen.").font(.footnote).foregroundStyle(.secondary) }

                }.listRowBackground(QuietTheme.panel)
}.remoteForm().navigationTitle("Apps & order").toolbar { EditButton() }
            .sheet(item: $selected) { app in HomeAppForm(app: app).environmentObject(settings).environmentObject(editor) }
    }
}

private struct HomeAppForm: View {
    let app: RemoteApp
    @EnvironmentObject private var settings: AppSettings
    @EnvironmentObject private var editor: HomeEditor
    @Environment(\.dismiss) private var dismiss
    @State private var uninstall = false
    @State private var busy = false
    var body: some View {
        NavigationStack {
            Form {
                Group {
                Toggle("Show on TV Home", isOn: Binding(get: { !settings.layout.hidden.contains(app.id) }, set: { visible in
                    settings.editLayout { $0.hidden.removeAll { $0 == app.id }; if !visible { $0.hidden.append(app.id) } }
                }))
                Button("Move up", systemImage: "arrow.up") { move(-1) }
                Button("Move down", systemImage: "arrow.down") { move(1) }
                Section {
                    if app.system { Text("System app · cannot uninstall") }
                    else { Button("Uninstall from TV", systemImage: "trash", role: .destructive) { uninstall = true }.disabled(!editor.ready || app.installed != true || busy) }
                } footer: { Text(editor.ready ? "The TV will ask for confirmation. Nothing is removed until you approve there." : "Open the TV tab with the TV on to sync installed apps before uninstalling.") }

                }.listRowBackground(QuietTheme.panel)
}.navigationTitle(app.name).toolbar { Button("Done") { dismiss() } }
                .confirmationDialog("Uninstall \(app.name) and its local data?", isPresented: $uninstall, titleVisibility: .visible) {
                    Button("Continue on TV", role: .destructive) { busy = true; Task {
                        defer { busy = false }
                        do { try await editor.uninstall(app); dismiss() } catch { settings.notice = error.localizedDescription }
                    } }
                }
        }.presentationDetents([.medium, .large])
    }
    private func move(_ offset: Int) {
        settings.editLayout { layout in
            guard let index = layout.order.firstIndex(of: app.id) else { return }
            let target = max(0, min(layout.order.count - 1, index + offset)); layout.order.remove(at: index); layout.order.insert(app.id, at: target)
        }
    }
}

struct ProfilesView: View {
    @EnvironmentObject private var settings: AppSettings
    @State private var adding = false
    @State private var name = ""
    var body: some View {
        List {
                Group {
            ForEach(settings.value.profiles) { profile in
                Button { settings.selectProfile(profile.id) } label: { HStack { Label(profile.name, systemImage: "person"); Spacer(); if settings.profile.id == profile.id { Image(systemName: "checkmark") } } }
            }.onDelete { offsets in
                guard settings.value.profiles.count - offsets.count > 0 else { settings.notice = String(localized: "Keep at least one profile."); return }
                settings.deleteProfiles(at: offsets)
            }
            Button("New profile", systemImage: "plus") { name = ""; adding = true }.disabled(settings.value.profiles.count >= 20)
            Text("Each profile’s draft is saved automatically on this phone. Switching profiles does not apply anything to the TV.").font(.footnote).foregroundStyle(.secondary)

                }.listRowBackground(QuietTheme.panel)
}.remoteForm().navigationTitle("Profiles").toolbar { EditButton() }
            .alert("New profile", isPresented: $adding) { TextField("Profile name", text: $name); Button("Create") { settings.addProfile(name) }; Button("Cancel", role: .cancel) {} }
    }
}

struct BackupsView: View {
    @EnvironmentObject private var settings: AppSettings
    @State private var importing = false
    @State private var exporting = false
    @State private var document: BackupDocument?
    @State private var restoring: HomeBackup?
    var body: some View {
        List {
                Group {
            Section {
                Button("Create backup", systemImage: "plus") { do { _ = try settings.backup() } catch { settings.notice = error.localizedDescription } }
                Button("Import backup", systemImage: "square.and.arrow.down") { importing = true }
            }
            Section("Saved backups") {
                ForEach(settings.backups) { backup in
                    HStack {
                        Button { restoring = backup } label: { VStack(alignment: .leading) { Text(backup.name); Text(backup.date, style: .date).font(.caption).foregroundStyle(.secondary) } }
                        Spacer()
                        Button { do { document = try BackupDocument(backup); exporting = true } catch { settings.notice = error.localizedDescription } } label: { Image(systemName: "square.and.arrow.up").frame(width: 44, height: 44) }.accessibilityLabel("Export " + backup.name)
                    }
                }
                if settings.backups.isEmpty { Text("No backups yet").foregroundStyle(.secondary) }
            }

                }.listRowBackground(QuietTheme.panel)
}.remoteForm().navigationTitle("Backup & restore")
            .fileImporter(isPresented: $importing, allowedContentTypes: [.json]) { result in
                do {
                    let url = try result.get(); let access = url.startAccessingSecurityScopedResource(); defer { if access { url.stopAccessingSecurityScopedResource() } }
                    let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
                    guard size <= 2_000_000 else { throw RemoteFailure.message("Backup exceeds 2 MB") }
                    restoring = try HomeBackup.decode(Data(contentsOf: url))
                } catch { settings.notice = error.localizedDescription }
            }
            .fileExporter(isPresented: $exporting, document: document, contentType: .json, defaultFilename: "TV-Home-backup") { result in if case .failure(let error) = result { settings.notice = error.localizedDescription } }
            .confirmationDialog("Restore this layout to the current profile’s draft?", isPresented: Binding(get: { restoring != nil }, set: { if !$0 { restoring = nil } }), titleVisibility: .visible) {
                Button("Restore draft") {
                    guard let backup = restoring else { return }
                    do { _ = try settings.backup(name: "Before restoring"); try settings.restore(backup) } catch { settings.notice = error.localizedDescription }
                    restoring = nil
                }
            } message: { Text("The TV changes only when you apply the draft.") }
    }
}

extension View {
    func remoteForm() -> some View { scrollContentBackground(.hidden).background(QuietTheme.background).tint(QuietTheme.cyan).toolbar(.visible, for: .navigationBar).toolbarBackground(QuietTheme.background, for: .navigationBar).toolbarBackground(.visible, for: .navigationBar) }
}

/// Weather by the clock on TV Home. The TV finds its own rough location (about 1 km) from nearby Wi-Fi, so there is no
/// city to type; it checks the forecast every 30 minutes while Home is on screen, never in the background.
struct WeatherRow: View {
    let home: LauncherHome
    @EnvironmentObject private var editor: HomeEditor
    @EnvironmentObject private var settings: AppSettings
    @State private var working = false
    private var detail: String {
        guard home.weather == true else { return String(localized: "Off") }
        if home.locationAllowed == false { return String(localized: "The TV can't share its location") }
        if let place = home.weatherPlace, !place.isEmpty { return String(localized: "From the TV · \(place)") }
        return String(localized: "Location from the TV")
    }
    var body: some View {
        Toggle(isOn: Binding(get: { home.weather == true }, set: { change($0) })) {
            HStack(spacing: 11) {
                Image(systemName: "cloud.sun").font(.system(size: 20)).frame(width: 25).foregroundStyle(.white)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Weather on TV").font(.system(size: 14, weight: .medium)).foregroundStyle(.white)
                    Text(verbatim: detail).font(.system(size: 12)).foregroundStyle(QuietTheme.muted)
                }
            }
        }
        .tint(Color(red: 71/255, green: 156/255, blue: 142/255)).disabled(working || !editor.ready)
        .padding(.horizontal, 13).padding(.vertical, 10).frame(minHeight: 61)
    }
    private func change(_ on: Bool) {
        working = true
        Task {
            defer { working = false }
            do { try await editor.setWeather(on) } catch { settings.notice = error.localizedDescription }
        }
    }
}

/// A look as it appears on the TV: a small capture shipped with the app (about 24 KB each), the symbol as a fallback.
struct LookPreview: View {
    let look: String
    var body: some View {
        Group {
            if let url = Bundle.main.url(forResource: look, withExtension: "jpg", subdirectory: "LookPreviews"),
               let image = UIImage(contentsOfFile: url.path) {
                Image(uiImage: image).resizable().aspectRatio(16 / 9, contentMode: .fill)
            } else {
                QuietTheme.panel.aspectRatio(16 / 9, contentMode: .fill)
            }
        }
        .frame(maxWidth: .infinity).clipped().accessibilityHidden(true)
    }
}

/// The twinkling stars and the comet of Orbit and Big type (Home 19). About 12 small redraws a second while Home is on
/// screen, none otherwise; off, the stars stay still and cost nothing.
struct MotionSetting: View {
    let home: LauncherHome
    @EnvironmentObject private var editor: HomeEditor
    @EnvironmentObject private var settings: AppSettings
    @State private var working = false
    var body: some View {
        Toggle(isOn: Binding(get: { home.motion != false }, set: { change($0) })) {
            HStack(spacing: 11) {
                Image(systemName: "sparkles").font(.system(size: 18)).frame(width: 25).foregroundStyle(.white)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Motion").font(.system(size: 14, weight: .medium)).foregroundStyle(.white)
                    Text("Twinkling stars and a passing comet").font(.system(size: 12)).foregroundStyle(QuietTheme.muted)
                }
            }
        }
        .tint(Color(red: 71/255, green: 156/255, blue: 142/255)).disabled(working || !editor.ready)
        .padding(.horizontal, 13).padding(.vertical, 10).frame(minHeight: 61)
        .accessibilityIdentifier("motionSetting")
    }
    private func change(_ on: Bool) {
        working = true
        Task {
            defer { working = false }
            do { try await editor.setMotion(on) } catch { settings.notice = error.localizedDescription }
        }
    }
}

/// Keep watching's cards on TV Home (Home 19): tinted glass, or frosted with the wallpaper blurred behind them. The
/// blurred copy is made once per wallpaper on the TV, so neither costs anything while Home is on screen.
struct FrostedGlassSetting: View {
    let home: LauncherHome
    @EnvironmentObject private var editor: HomeEditor
    @EnvironmentObject private var settings: AppSettings
    @State private var working = false
    var body: some View {
        Toggle(isOn: Binding(get: { home.keepWatchingFrost == true }, set: { change($0) })) {
            HStack(spacing: 11) {
                Image(systemName: "square.on.square.intersection.dashed").font(.system(size: 18)).frame(width: 25).foregroundStyle(.white)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Frosted glass").font(.system(size: 14, weight: .medium)).foregroundStyle(.white)
                    Text("Keep watching's cards show your wallpaper, softly blurred").font(.system(size: 12)).foregroundStyle(QuietTheme.muted)
                }
            }
        }
        .tint(Color(red: 71/255, green: 156/255, blue: 142/255)).disabled(working || !editor.ready)
        .padding(.horizontal, 13).padding(.vertical, 10).frame(minHeight: 61)
        .accessibilityIdentifier("frostedGlassSetting")
    }
    private func change(_ on: Bool) {
        working = true
        Task {
            defer { working = false }
            do { try await editor.setKeepWatchingFrost(on) } catch { settings.notice = error.localizedDescription }
        }
    }
}

/// Keep watching on TV Home itself (Home 17): up to three shows above the dock (Home 19), See all for the rest.
struct KeepWatchingRowSetting: View {
    let home: LauncherHome
    @EnvironmentObject private var editor: HomeEditor
    @EnvironmentObject private var settings: AppSettings
    @State private var working = false
    var body: some View {
        Toggle(isOn: Binding(get: { home.keepWatchingRow == true }, set: { change($0) })) {
            HStack(spacing: 11) {
                Image(systemName: "play.rectangle.on.rectangle").font(.system(size: 18)).frame(width: 25).foregroundStyle(.white)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Keep watching on Home").font(.system(size: 14, weight: .medium)).foregroundStyle(.white)
                    Text("Shows you left halfway, above the dock").font(.system(size: 12)).foregroundStyle(QuietTheme.muted)
                }
            }
        }
        .tint(Color(red: 71/255, green: 156/255, blue: 142/255)).disabled(working || !editor.ready)
        .padding(.horizontal, 13).padding(.vertical, 10).frame(minHeight: 61)
        .accessibilityIdentifier("keepWatchingRowSetting")
    }
    private func change(_ on: Bool) {
        working = true
        Task {
            defer { working = false }
            do { try await editor.setKeepWatchingRow(on) } catch { settings.notice = error.localizedDescription }
        }
    }
}

/// How TV Home looks (1.1). Each look switches on features the TV's Home already has; apps, order and wallpaper stay.
struct LookView: View {
    @EnvironmentObject private var editor: HomeEditor
    @EnvironmentObject private var settings: AppSettings
    @State private var working: String?
    static func name(_ look: String) -> LocalizedStringKey {
        switch look {
        case "calm": return "Calm"; case "glass": return "Glass"; case "gallery": return "Gallery"
        case "orbit": return "Orbit"; case "bigtype": return "Big type"; case "corkboard": return "Corkboard"; case "noir": return "Noir"
        default: return "Cinema"
        }
    }
    private static func detail(_ look: String) -> LocalizedStringKey {
        switch look {
        case "calm": return "One quiet row of named apps; the big clock after a minute"
        case "glass": return "Your wallpaper behind a frosted glass dock"
        case "gallery": return "Your photo first, with one row of apps over it"
        case "orbit": return "Your apps as planets on an orbit, under a starry sky"
        case "bigtype": return "App names in large type over your wallpaper"
        case "corkboard": return "Your apps as pinned photos, shows on sticky notes"
        case "noir": return "A detective's office: every app is a case file"
        default: return "The app in focus fills the top with its colour"
        }
    }
    private static func symbol(_ look: String) -> String {
        switch look {
        case "calm": return "clock"; case "glass": return "square.stack"; case "gallery": return "photo"
        case "orbit": return "circle.circle"; case "bigtype": return "textformat.size"; case "corkboard": return "pin"; case "noir": return "magnifyingglass"
        default: return "sparkles.tv"
        }
    }
    private var current: String { editor.snapshot?.home?.look ?? "cinema" }
    var body: some View {
        QuietPage {
            QuietCaption(text: "How the Home screen on your TV looks. Your apps, order and wallpaper stay the same.")
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                ForEach(editor.snapshot?.home?.lookChoices ?? LauncherHome.looks, id: \.self) { look in
                    Button { pick(look) } label: {
                        VStack(alignment: .leading, spacing: 8) {
                            // A picture of the look on a TV (emulator capture, Resources/LookPreviews; his ask, 29 Nov).
                            ZStack(alignment: .topTrailing) {
                                LookPreview(look: look)
                                if working == look { ProgressView().controlSize(.small).padding(8) }
                                else if current == look { Image(systemName: "checkmark.circle.fill").font(.system(size: 20)).foregroundStyle(.white, QuietTheme.cyan).padding(6) }
                            }
                            Text(Self.name(look)).font(.system(size: 15, weight: .semibold)).padding(.horizontal, 10)
                            Text(Self.detail(look)).font(.system(size: 11)).foregroundStyle(QuietTheme.muted).fixedSize(horizontal: false, vertical: true)
                                .padding(.horizontal, 10).padding(.bottom, 10)
                        }
                        .foregroundStyle(.white).frame(maxWidth: .infinity, alignment: .topLeading)
                        .background(QuietTheme.panel, in: RoundedRectangle(cornerRadius: 16))
                        .clipShape(RoundedRectangle(cornerRadius: 16))
                        .overlay(RoundedRectangle(cornerRadius: 16).stroke(current == look ? QuietTheme.cyan : QuietTheme.edge, lineWidth: current == look ? 2 : 1))
                    }.buttonStyle(.plain).disabled(working != nil || !editor.ready)
                        .accessibilityAddTraits(current == look ? .isSelected : [])
                }
            }
            if let home = editor.snapshot?.home, home.supports("motion"), ["orbit", "bigtype"].contains(current) {
                QuietCard { MotionSetting(home: home) }
            }
            if let home = editor.snapshot?.home, home.supports("keepWatchingFrost") {
                QuietCard { FrostedGlassSetting(home: home) }
            }
            QuietCaption(text: "Changes apply to the TV right away.")
        }.quietNavigation("Look")
    }
    private func pick(_ look: String) {
        guard look != current else { return }
        working = look
        Task {
            defer { working = nil }
            do { try await editor.setLook(look) } catch { settings.notice = error.localizedDescription }
        }
    }
}


// MARK: - Keep watching (the TV's Continue watching list, through Purio Home)

/// The TV tab's strip: up to 10 shows, newest first, swiped sideways. Tap one for Resume on TV / Remove.
struct KeepWatchingStrip: View {
    let tvName: String
    let shows: [WatchingShow]
    @State private var picked: WatchingShow?
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                QuietSectionTitle(title: String(format: String(localized: "Keep watching on %@"), tvName))
                Spacer()
                NavigationLink { KeepWatchingAllView(shows: shows) } label: {
                    Text("See all").font(.system(size: 13, weight: .medium)).foregroundStyle(QuietTheme.cyan).frame(minHeight: 44)
                }.accessibilityIdentifier("keepWatchingSeeAll")
            }
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 10) {
                    ForEach(shows.prefix(10)) { show in
                        Button { picked = show } label: { KeepWatchingCard(show: show) }
                            .buttonStyle(.plain)
                            .accessibilityElement(children: .combine)
                            .accessibilityHint(Text("Shows Resume on TV"))
                            .accessibilityIdentifier("keepWatchingCard")
                    }
                }.padding(.trailing, 20)
            }.padding(.trailing, -20)
        }
        .sheet(item: $picked) { show in KeepWatchingSheet(show: show) }
    }
}

/// See all: every show Home sent (up to 50), newest first, one row each. Tap one for Resume on TV / Remove.
struct KeepWatchingAllView: View {
    let shows: [WatchingShow]
    @EnvironmentObject private var editor: HomeEditor
    @State private var picked: WatchingShow?
    /// The list follows removals made from the sheet.
    private var current: [WatchingShow] { editor.keepWatching?.items ?? shows }
    var body: some View {
        QuietPage {
            QuietCard {
                ForEach(current) { show in
                    Button { picked = show } label: {
                        HStack(spacing: 12) {
                            ZStack(alignment: .bottomLeading) {
                                KeepWatchingPoster(show: show)
                                if let progress = show.progress {
                                    GeometryReader { proxy in
                                        ZStack(alignment: .leading) {
                                            Rectangle().fill(.white.opacity(0.18))
                                            Rectangle().fill(QuietTheme.cyan).frame(width: proxy.size.width * progress)
                                        }
                                    }.frame(height: 3)
                                }
                            }
                            .frame(width: 96, height: 54).clipShape(RoundedRectangle(cornerRadius: 9))
                            VStack(alignment: .leading, spacing: 3) {
                                Text(verbatim: show.title).font(.system(size: 14, weight: .semibold)).lineLimit(1)
                                Text(verbatim: [KeepWatchingText.app(show.package), KeepWatchingText.detail(show)].filter { !$0.isEmpty }.joined(separator: " · "))
                                    .font(.system(size: 12)).foregroundStyle(QuietTheme.muted).lineLimit(2).fixedSize(horizontal: false, vertical: true)
                            }
                            Spacer(minLength: 6)
                            Image(systemName: "play.fill").font(.system(size: 12)).foregroundStyle(QuietTheme.cyan)
                                .frame(width: 34, height: 34).background(QuietTheme.cyan.opacity(0.16), in: Circle()).accessibilityHidden(true)
                        }
                        .padding(.horizontal, 13).padding(.vertical, 10).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain).accessibilityElement(children: .combine).accessibilityIdentifier("keepWatchingRow")
                    if show.id != current.last?.id { Divider().overlay(QuietTheme.edge) }
                }
            }
            QuietCaption(text: "From your TV's Continue watching list: apps that keep it show here. Tap one to pick up where you left off.")
        }
        .quietNavigation("Keep watching")
        .sheet(item: $picked) { show in KeepWatchingSheet(show: show) }
    }
}

struct KeepWatchingCard: View {
    let show: WatchingShow
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ZStack(alignment: .bottomLeading) {
                KeepWatchingPoster(show: show).frame(width: 154, height: 87)
                if let progress = show.progress {
                    GeometryReader { proxy in
                        ZStack(alignment: .leading) {
                            Rectangle().fill(.white.opacity(0.18))
                            Rectangle().fill(QuietTheme.cyan).frame(width: proxy.size.width * progress)
                        }
                    }.frame(height: 4)
                }
            }
            .frame(width: 154, height: 87)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(QuietTheme.edge, lineWidth: 1))
            .overlay(alignment: .bottomTrailing) {
                Image(systemName: "play.fill").font(.system(size: 11)).foregroundStyle(.white)
                    .frame(width: 28, height: 28).background(QuietTheme.background.opacity(0.72), in: Circle()).padding(8).padding(.bottom, 2)
                    .accessibilityHidden(true)
            }
            Text(verbatim: show.title).font(.system(size: 13, weight: .semibold)).lineLimit(1)
            Text(verbatim: KeepWatchingText.detail(show)).font(.system(size: 11)).foregroundStyle(QuietTheme.muted).lineLimit(1)
        }.frame(width: 154, alignment: .leading)
    }
}

/// The poster Home sent, or the app's name on a plain tile.
struct KeepWatchingPoster: View {
    let show: WatchingShow
    var tile = QuietTheme.panel
    var body: some View {
        if let data = show.posterJPEG, let image = UIImage(data: data) {
            Image(uiImage: image).resizable().scaledToFill()
        } else {
            ZStack(alignment: .topLeading) {
                Rectangle().fill(tile)
                Text(verbatim: KeepWatchingText.app(show.package)).font(.system(size: 10, weight: .bold)).textCase(.uppercase)
                    .foregroundStyle(.white.opacity(0.85)).padding(8)
            }
        }
    }
}

enum KeepWatchingText {
    /// "S2 · E5 · 23 min left", "48 min left", or the episode alone.
    static func detail(_ show: WatchingShow) -> String {
        let left = show.minutesLeft.map { String(localized: "\($0) min left") }
        return [show.episode.isEmpty ? nil : show.episode, left].compactMap { $0 }.joined(separator: " · ")
    }
    static func app(_ package: String) -> String {
        TVSession.appName(for: package) ?? RemoteApp.known.first { $0.id == package }?.name ?? package.split(separator: ".").last.map(String.init) ?? package
    }
}

/// Tap a show: its picture, how far in, Resume on TV, Remove from Keep watching.
struct KeepWatchingSheet: View {
    let show: WatchingShow
    @EnvironmentObject private var editor: HomeEditor
    @Environment(\.dismiss) private var dismiss
    @State private var working = false
    @State private var problem = ""
    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            ZStack(alignment: .bottomLeading) {
                KeepWatchingPoster(show: show, tile: QuietTheme.background).frame(maxWidth: .infinity).frame(height: 180)
                if let progress = show.progress {
                    GeometryReader { proxy in
                        ZStack(alignment: .leading) {
                            Rectangle().fill(.white.opacity(0.18))
                            Rectangle().fill(QuietTheme.cyan).frame(width: proxy.size.width * progress)
                        }
                    }.frame(height: 5)
                }
            }
            .frame(height: 180).clipShape(RoundedRectangle(cornerRadius: 16))
            .overlay(alignment: .topLeading) {
                // On a poster the app's name sits on top of it; without one the tile already shows it.
                if show.posterJPEG != nil {
                    Text(verbatim: KeepWatchingText.app(show.package)).font(.system(size: 11, weight: .bold)).textCase(.uppercase)
                        .foregroundStyle(.white.opacity(0.9)).padding(12).shadow(radius: 3)
                }
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(verbatim: show.title).font(.system(size: 20, weight: .semibold))
                let detail = KeepWatchingText.detail(show)
                if !detail.isEmpty { Text(verbatim: detail).font(.system(size: 14)).foregroundStyle(QuietTheme.muted) }
            }
            if !problem.isEmpty { Text(verbatim: problem).font(.footnote).foregroundStyle(.orange) }
            Button {
                act { try await editor.resume(show); dismiss() }
            } label: {
                Label("Resume on TV", systemImage: "play.fill").frame(maxWidth: .infinity)
            }.buttonStyle(QuietPrimaryStyle()).disabled(working).accessibilityIdentifier("resumeOnTV")
            Button("Remove from Keep watching") { act { try await editor.hide(show); dismiss() } }
                .font(.system(size: 14, weight: .medium)).foregroundStyle(QuietTheme.muted).frame(maxWidth: .infinity, minHeight: 44).disabled(working)
        }
        .padding(.horizontal, 22).padding(.top, 28).padding(.bottom, 12)
        .frame(maxHeight: .infinity, alignment: .top)
        .presentationDetents([.height(470), .large]).presentationDragIndicator(.visible).presentationBackground(QuietTheme.panel)
    }
    private func act(_ work: @escaping () async throws -> Void) {
        working = true; problem = ""
        Task { do { try await work() } catch { problem = error.localizedDescription }; working = false }
    }
}
