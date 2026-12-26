#!/usr/bin/env bash
# Baut linux/build/PocketMusic-Setup.exe (Windows 10/11, 64 Bit) mit eigenem Python und mpv. Braucht makensis und unzip.
# Aufruf: scripts/build-windows.sh [buildId]
set -euo pipefail
cd "$(dirname "$0")/.."
BUILD_ID=${1:-$(date +%s)}
VER=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
MPV=0.42.0 MPV_SHA=c7d4ff6a67dd33659f71d81efa56335fea2213c7522fd67235f3abf0d9ea1dbd
PY=3.14.11 PY_SHA=52b9775fe08eb7344068fb2ea161482cd78fdccbbe921603271cd60aaaec5964
CACHE=${XDG_CACHE_HOME:-$HOME/.cache}/pocketmusic; mkdir -p "$CACHE" linux/build
OUT=$PWD/linux/build/PocketMusic-Setup.exe
TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
umask 022

get() {  # URL, SHA-256 -> Datei im Zwischenspeicher
  local f; f=$CACHE/$(basename "$1")
  [ -f "$f" ] || { curl -fsSL "$1" -o "$f.part"; mv "$f.part" "$f"; }
  echo "$2  $f" | sha256sum -c --quiet >&2 || { rm -f "$f"; echo "Prüfsumme stimmt nicht: $1" >&2; exit 1; }
  echo "$f"
}
MPV_ZIP=$(get "https://github.com/mpv-player/mpv/releases/download/v$MPV/mpv-v$MPV-x86_64-w64-mingw32-full.zip" $MPV_SHA)
PY_ZIP=$(get "https://www.python.org/ftp/python/$PY/python-$PY-embed-amd64.zip" $PY_SHA)

R=$TMP/PocketMusic
scripts/stage-pc.sh "$R/app/pocketmusic" "$VER" "$BUILD_ID"
rm "$R/app/pocketmusic/app.py"
install -m644 linux/packaging/PocketMusic.ico "$R/"
unzip -q "$PY_ZIP" -d "$R/python"
# Dieses Python sieht nur sich selbst und die App
printf 'python%s.zip\r\n.\r\n..\\app\r\n' "$(echo $PY | cut -d. -f1,2 | tr -d .)" > "$(ls "$R"/python/python*._pth)"
unzip -q "$MPV_ZIP" mpv.exe LICENSE.GPL -d "$R/mpv"
cat > "$R/LIZENZEN.txt" <<TXT
PocketMusic bringt diese Programme unverändert mit:

mpv $MPV (GPL, siehe mpv\\LICENSE.GPL)
  Programm:   https://github.com/mpv-player/mpv/releases/tag/v$MPV
  Quelltext:  https://github.com/mpv-player/mpv/archive/refs/tags/v$MPV.tar.gz

Python $PY (PSF License, siehe python\\LICENSE.txt)
  Quelltext:  https://www.python.org/downloads/source/
TXT
sed -i 's/$/\r/' "$R/LIZENZEN.txt"
makensis -V2 -INPUTCHARSET UTF8 -DVER="$VER" -DBUILD="$BUILD_ID" -DSRC="$R" -DOUT="$OUT" linux/packaging/windows.nsi >&2
ls "$OUT"
