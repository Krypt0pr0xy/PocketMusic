#!/usr/bin/env bash
# Baut die Release-APK und die PC-Pakete und legt sie auf den Branch "apk" (ein einziger Commit, wird jedes Mal ersetzt).
# version.json dort liest die Update-Funktion der App.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f keystore.properties ] || { echo "keystore.properties fehlt: Updates brauchen denselben Schlüssel." >&2; exit 1; }
URL=https://github.com/Krypt0pr0xy/PocketMusic/raw/apk/PocketMusic.apk
BUILD_ID=$(date +%s)
./gradlew -q assembleRelease -PbuildId="$BUILD_ID"
scripts/build-linux.sh "$BUILD_ID" >/dev/null
scripts/build-windows.sh "$BUILD_ID" >/dev/null
APK=app/build/outputs/apk/release/app-release.apk
VER=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
CODE=$(grep -oP 'versionCode = \K[0-9]+' app/build.gradle.kts)
REV=$(git rev-parse --short HEAD)
SHA=$(sha256sum "$APK" | cut -d' ' -f1)
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
git -C "$TMP" init -q -b apk
cp "$APK" "$TMP/PocketMusic.apk"
cp linux/build/PocketMusic.deb linux/build/PocketMusic.pkg.tar.zst linux/build/PocketMusic-Setup.exe "$TMP/"
printf '{"versionCode":%s,"buildId":%s,"versionName":"%s","commit":"%s","sha256":"%s","url":"%s"}\n' \
  "$CODE" "$BUILD_ID" "$VER" "$REV" "$SHA" "$URL" > "$TMP/version.json"
printf 'PocketMusic %s (Commit %s)\n\n- Android: %s\n- Windows: %s\n- Debian/Ubuntu/Mint: %s\n- Arch/Manjaro: %s\n' "$VER" "$REV" "$URL" "${URL%.apk}-Setup.exe" "${URL%.apk}.deb" "${URL%.apk}.pkg.tar.zst" > "$TMP/README.md"
git -C "$TMP" add -A
git -C "$TMP" commit -qm "APK $VER ($REV)"
git fetch -q "$TMP" apk
git push -qf origin FETCH_HEAD:refs/heads/apk
echo "$URL"
