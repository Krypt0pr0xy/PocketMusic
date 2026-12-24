#!/usr/bin/env bash
# Baut linux/build/PocketMusic.deb (Debian 12+, Ubuntu 22.04+, Mint) und linux/build/PocketMusic.pkg.tar.zst (Arch, Manjaro).
# Aufruf: scripts/build-linux.sh [buildId]
set -euo pipefail
cd "$(dirname "$0")/.."
BUILD_ID=${1:-$(date +%s)}
VER=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
URL=https://github.com/Krypt0pr0xy/PocketMusic
WHO="PocketMusic <pocketmusic@users.noreply.github.com>"
APP=de.pocketmusic.PocketMusic
OUT=$PWD/linux/build; mkdir -p "$OUT"
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
R=$TMP/root; L=$R/usr/lib/pocketmusic/pocketmusic
umask 022
install -d "$L"
install -m644 linux/pocketmusic/*.py app/src/main/assets/web/index.html "$L/"
PYTHONPATH=linux PYTHONDONTWRITEBYTECODE=1 python3 -c 'import json; from pocketmusic import resources; print(json.dumps(resources.themes()))' > "$L/themes.json"
printf '{"version":"%s","buildId":%s}\n' "$VER" "$BUILD_ID" > "$L/build.json"
install -Dm755 linux/packaging/pocketmusic "$R/usr/bin/pocketmusic"
install -Dm644 linux/packaging/$APP.desktop "$R/usr/share/applications/$APP.desktop"
install -Dm644 linux/packaging/$APP.svg "$R/usr/share/icons/hicolor/scalable/apps/$APP.svg"
SIZE=$(du -sk "$R" | cut -f1)

# ---- Debian
D=$TMP/deb; cp -a "$R" "$D"; mkdir "$D/DEBIAN"
cat > "$D/DEBIAN/control" <<TXT
Package: pocketmusic
Version: $VER
Architecture: all
Maintainer: $WHO
Installed-Size: $SIZE
Depends: python3 (>= 3.10), python3-gi, gir1.2-gtk-3.0, gir1.2-webkit2-4.1, mpv
Recommends: mpv-mpris
Section: sound
Priority: optional
Homepage: $URL
Description: Musik- und Videoplayer für PC und Handy
 Spielt die Musik und Videos des PCs ab und verbindet sich im WLAN mit
 PocketMusic auf dem Handy, um es zu steuern und zu befüllen.
TXT
dpkg-deb --root-owner-group -Zxz --build "$D" "$OUT/PocketMusic.deb" >/dev/null

# ---- Arch
{
  echo "pkgname = pocketmusic"; echo "pkgbase = pocketmusic"; echo "pkgver = $VER-1"
  echo "pkgdesc = Musik- und Videoplayer für PC und Handy"
  echo "url = $URL"; echo "builddate = $BUILD_ID"; echo "packager = $WHO"
  echo "size = $((SIZE * 1024))"; echo "arch = any"; echo "license = custom"
  for d in "python>=3.10" python-gobject gtk3 webkit2gtk-4.1 mpv; do echo "depend = $d"; done
  echo "optdepend = mpv-mpris: Medientasten"
} > "$R/.PKGINFO"
(cd "$R"
 LANG=C fakeroot -- bsdtar -czf .MTREE --format=mtree \
   --options='!all,use-set,type,uid,gid,mode,time,size,sha256,link' .PKGINFO usr
 LANG=C fakeroot -- bsdtar -cf - .MTREE .PKGINFO usr | zstd -qf -19 -o "$OUT/PocketMusic.pkg.tar.zst")
ls "$OUT"/PocketMusic.*
