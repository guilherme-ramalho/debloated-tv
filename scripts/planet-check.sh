#!/usr/bin/env bash
# Renders Orbit's planets for ten kinds of app icon (adaptive, square, rounded square, one-colour logos light and dark,
# multicolour, old round icons, tiny icons, banner only, logo plus banner) with Home's own HomeScene.planet, on the
# running TV emulator, and writes one sheet to look at: ios/build/planet-check/sheet.png. Changes nothing on a TV.
#   scripts/planet-check.sh            (needs scripts/tv-emulator.sh start first)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ADB="$SDK/platform-tools/adb -s emulator-5554"
JAVA_BIN="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}/bin"
OUT="$ROOT/ios/build/planet-check"; mkdir -p "$OUT/cls"
(cd "$ROOT/tv-launcher/launcher" && ./gradlew -q assembleDebug)   # debug: not minified, so the method keeps its name
"$JAVA_BIN/javac" -nowarn -source 8 -target 8 -cp "$(ls -d "$SDK"/platforms/android-3* | tail -1)/android.jar" -d "$OUT/cls" "$ROOT/scripts/planet-check/IconLab.java" 2>/dev/null
"$(ls -d "$SDK"/build-tools/* | tail -1)/d8" --output "$OUT" --min-api 30 "$OUT"/cls/*.class
$ADB push "$ROOT/tv-launcher/launcher/app/build/outputs/apk/debug/app-debug.apk" /data/local/tmp/home-debug.apk >/dev/null
$ADB push "$OUT/classes.dex" /data/local/tmp/iconlab.dex >/dev/null
$ADB shell "rm -rf /data/local/tmp/planets; mkdir -p /data/local/tmp/planets; CLASSPATH=/data/local/tmp/iconlab.dex app_process / IconLab /data/local/tmp/home-debug.apk /data/local/tmp/planets"
$ADB pull /data/local/tmp/planets/. "$OUT/" >/dev/null
python3 - "$OUT" <<'PY'
import sys
from PIL import Image
out = sys.argv[1]
names = ['1-adaptive', '2-square', '3-rounded-square', '4-white-logo', '5-dark-logo', '6-multicolour', '7-round-padded',
         '8-tiny-plus-banner', '9-banner-only', '10-white-logo-banner']
sheet = Image.new('RGB', (5 * 200, 2 * 200), (11, 16, 38))
for i, n in enumerate(names):
    sheet.paste(Image.open(f'{out}/{n}.png').convert('RGB').resize((180, 180)), ((i % 5) * 200 + 10, (i // 5) * 200 + 10))
sheet.save(f'{out}/sheet.png')
print(f'{out}/sheet.png')
PY
