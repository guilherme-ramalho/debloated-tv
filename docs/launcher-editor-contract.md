# Launcher editor: mobile contract, TV implementation pending

Version 2. The iPhone side lives in `ios/Sources/Core/LauncherClient.swift` and `ios/Sources/App/HomeEditor.swift`; the TV side lives in the launcher (`Editor*.java` in com.gathin.tvhome). Normal navigation and foreground-app identity keep using Android TV Remote Service v2 directly.

## No second pairing

The editor reuses the trust the remote already has. Opening a session briefly starts an invisible activity on the TV, which some streaming apps treat as an interruption, so the phone opens one by itself only when the remote reports Home (`com.gathin.tvhome`) in front. With any other app or input in front it asks first (the remote reports the app, not whether it is playing). In standby it waits. To open a session, the phone:

1. Creates a fresh random 32-byte key.
2. Sends `tvhome://phone-edit?k=<base64url key, no padding>` as an app link through the paired remote connection. Over the network, only a phone paired with the TV's remote service can deliver it (an app installed on the TV could start the activity itself, which reaches only the editor's own operations; the activity is not BROWSABLE, so web pages can't). The launcher's `EditorLinkActivity` (Theme.NoDisplay, finishes at once) starts `EditorServer` with that key.
3. Connects over plain TCP to port 9764, retrying for up to 10 seconds while the listener starts. Before sending the link it checks the remote connection has heard from the TV in the last 12 seconds (the TV pings every few seconds) and reconnects the remote first if not, since a socket can die silently while the phone sleeps. Up to three tries, each with a fresh key; a session that drops while the TV tab is open reconnects by itself (at most three times a minute).

The TV listens only until one phone proves the key. It serves that phone and closes when the phone disconnects, after 45 seconds without a frame, or after 20 minutes. It also closes after 30 seconds if no phone connects, or after 3 failed attempts. A key is never accepted twice; a new session sends a new link. The phone keeps its session while the app is in the foreground, whichever tab is open (a ping every 15 seconds), and closes it when the app goes to the background; opening the TV tab or returning to the app reconnects if needed. Nothing runs on the TV outside a session.

## Framing and encryption

Each message is unsigned-varint length + bytes; the editor frame limit is 4 MiB.

- Phone → TV: `"TVH2"` + 16-byte phone nonce + 8-byte key ID (HKDF-SHA256(key, no salt, `tvhome-editor v2 key-id`, 8 bytes)). A listener started for a different key closes the connection at once without counting a failed attempt; the phone retries for up to 10 seconds, so a listener left over from an earlier link cannot turn a newer key away. TV → phone: `"TVH2"` + 16-byte TV nonce.
- Keys: HKDF-SHA256(key, salt = phone nonce + TV nonce, info = `tvhome-editor v2 phone-to-tv` or `tvhome-editor v2 tv-to-phone`, 32 bytes).
- Every later frame is AES-256-GCM `nonce(12) + ciphertext + tag(16)`. The nonce is 4 zero bytes + a big-endian counter starting at 0 in each direction. Frames must arrive in order; anything that fails to open ends the session. The first frame that opens proves the key.
- `EditorTest` (launcher) and `EditorCipherTests` (iPhone) check the same known-answer vector.

Plaintext is UTF-8 JSON. Requests use a fresh UUID and have a 20-second timeout:

```json
{"type":"request","id":"UUID","operation":"snapshot","payload":{}}
```

```json
{"type":"response","id":"UUID","ok":true,"result":{}}
```

Failures: `{"type":"response","id":"UUID","ok":false,"error":"Readable reason"}`. Keepalive: `{"type":"ping"}` / `{"type":"pong"}` every 15 seconds during a session. The client never automatically retries mutations. If a response is lost, refresh before deciding whether to repeat a change.

## Snapshot and operations

`LauncherSnapshot` in `ios/Sources/Core/Preferences.swift` is the Codable wire schema. A snapshot contains `revision`, `layout`, `apps`, `inputs`, optional `sleepDeadline` (Unix seconds), optional base64 `wallpaperJPEG`, and (1.1+) optional `home`: `features` (what this build lets the phone change: `weather`, `sleepTimer`, `looks`), `look`, `weather`, `weatherAuto`, `weatherPlace`, `locationAllowed` and `version` (the launcher's versionCode; missing means 12, the build app 1.0 shipped). The app offers "Update Home screen" only when the APK it carries (`Resources/Launcher/tvhome.json`, written by `scripts/bundle-launcher.sh` from the APK) has a higher versionCode. The app shows a setting only when its feature is listed, so older launchers simply don't offer it.

- `layout`: `dockCount` (1–7), package-ID `order`, `hidden`, and `wallpaper` (`quiet-night`, `aurora`, `dusk`, or `photo-UUID`). Hidden apps do not consume dock slots. On the TV the three presets are drawn as a gradient behind Home (EditorBackground) with no picture in memory. A photo is centre-cropped to 1280×720 on the phone before sending, so Home holds about 1.8 MB for it in RGB_565, and Home releases it under memory pressure while it is in the background (WallpaperPlayer.trim).
- `apps`: up to 200 objects with `id`, `name`, `launchURL`, optional `logo`, optional `installed`, and `system`. Derive installed/system flags from Android package data. Return launch intents that target that app; validate all incoming package IDs independently.
- `inputs`: up to 40 objects with stable `id`, readable `name`, and real `launchURL`. Never infer HDMI ports from PS5/Switch labels.
- `snapshot`: no mutation; return the current snapshot and wallpaper bytes when a photo layout is active.
- `applyLayout`: payload `expectedRevision`, `layout`, optional `wallpaperJPEG`. Reject stale revisions, invalid images, invalid package IDs, invalid bounds and unsupported presets. Write atomically, then return the actual new snapshot. Photo UUIDs refer to the supplied image; persist the new asset before changing layout. Every apply also writes `ambient_glow: false`, `cinematic_scrim: 55` and `cinematic_art: 20`, so the chosen wallpaper (preset or photo) shows, also in the Cinema look.
- `homeSettings` (1.1+): payload `weather` (bool), `look` (`cinema`, `calm`, `glass`, `gallery`; Home 19 adds the whole-screen looks `orbit`, `bigtype`, `corkboard`, `noir`, written as `home_scene` and listed in the snapshot's `home.looks`) and/or `keepWatchingRow` (bool, Home 17+, feature `keepWatchingRow`: writes `keep_watching_row` to config.json; Home then shows up to four Keep watching shows above the dock, with See all for the rest, reading the list each time Home comes back to the front; Home 19: up to three glass cards as wide as the dock band, fewer when the band is short, See all as a pill; the snapshot's `home.keepWatchingRow` carries the current value) and/or `motion` (bool, Home 19+, feature `motion`: writes `home_motion`, the stars and comet of Orbit and Big type; snapshot `home.motion`, true when unset) and/or `keepWatchingFrost` (bool, Home 19+, feature `keepWatchingFrost`: writes `keep_watching_frost`; the row's cards show a small blurred copy of the wallpaper, made once per picture, instead of tinted glass; snapshot `home.keepWatchingFrost`). A look is a preset of existing config.json switches (`HomeLooks`); the values it replaces are kept in `look_saved` so the next look starts from the theme's own. Weather: On writes `"weather": {"enabled": true, "auto": true}` to config.json (the TV's own rough location, `TvLocation`); off writes `{"enabled": false}`. Home redraws and the response is a fresh snapshot.
- `uninstall`: payload `package`. Reject system/protected packages and the launcher/helpers. Open Android’s uninstall confirmation. Return `{"status":"confirmationRequired"}`; this is not an uninstall-success response. Refresh package data after the TV activity returns.
- `sleepTimer`: payload `minutes` (1–240, or 0 to cancel). The launcher (`SleepTimer`) sets one AlarmManager alarm and returns a snapshot with the confirmed `sleepDeadline`. When it fires, the bound remote-key helper (`HomeKeyService` or `InputKeyService`) performs `GLOBAL_ACTION_LOCK_SCREEN`, which puts the TV in standby (Android 9+). With no helper bound it rejects the request instead of accepting a timer it can't run. A reboot drops the timer (the deadline is saved with the boot count).

- `inputs` (Home 18+, feature `inputs`): no payload. Returns `{"inputs": [{"id", "name", "kind": "hdmi"|"av"|"live", "connected"?: bool}]}`, at most 40: the same rows, order and names as Home's own Inputs menu (HDMI first; a CEC device takes its port's row as "Apple TV · HDMI 1"; a port named in the TV's Settings reads "PlayStation · HDMI 2"; then AV; then Live TV, id `live-tv`, when the TV has a tuner and a Live TV app). Hidden inputs and ports the profile's `input_sources` leaves out stay out. `connected` is missing when the TV can't tell.
- `openInput` (Home 18+): payload `id` (one the TV listed just now). Home switches through its own Inputs-menu route (vendor sources, Live TV app first), started with a token only Home's editor knows. Response `{"status": "opened"}`.
- `keepWatching` (Home 14+, feature `keepWatching`): no payload. Home reads Android's Continue watching list (Watch Next, `TvContract.WatchNextPrograms`; needs `READ_TV_LISTINGS`, granted by the phone's install/update) only now, and returns `{"allowed": bool, "items": [...]}`: up to 50 (Home 16+; 10 before), newest first, one per show (`package` + `title`), however old or far watched (Home 15+), leaving out ones without a title or link and ones the person removed (until watched again). Each item: `id` (the row id, as a string), `package`, `title`, `episode` ("S2 · E5[ · title]" or ""), `positionMs`, `durationMs`, `lastWatched` (Unix seconds), optional base64 `posterJPEG` (320 px wide, from the app's own poster; 6 s for all posters at most). `allowed: false` with no items when the permission is missing.
- `resumeWatching` (Home 14+): payload `id`. Opens the row's own intent link, only if it targets the app that wrote the row. Returns `{"status":"opened"}`.
- `hideWatching` (Home 14+): payload `id`. Leaves the show out until it is watched again (kept on the TV, at most 100) and returns the new list.

Android must enforce these checks even if a modified client skips them. The adapter belongs inside the existing launcher, on demand; it must not reintroduce the removed playback-title companion or continuously poll media state.

## Deferred acceptance checks

With the TV available: implement the adapter; verify the link starts a session, a wrong key is refused and the listener closes after the session; apply and restore a draft including photos; reject stale revision without losing layout; confirm hide versus actual uninstall; sync and launch real inputs; verify a timer after iPhone disconnects; verify listener shutdown and baseline volume/shortcuts/weather/wake. Test keyboard, Siri, saved actions, widgets and Control Center on the physical iPhone. No TV-backed feature should be marked complete until its actual result is observed.
