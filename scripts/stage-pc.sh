#!/usr/bin/env bash
# Stellt das Programm der PC-Version in einem Ordner zusammen: scripts/stage-pc.sh <Ordner> <Version> <buildId>
set -euo pipefail
cd "$(dirname "$0")/.."
install -d "$1"
install -m644 linux/pocketmusic/*.py app/src/main/assets/web/index.html linux/packaging/de.pocketmusic.PocketMusic.svg "$1/"
PYTHONPATH=linux PYTHONDONTWRITEBYTECODE=1 python3 -c 'import json; from pocketmusic import resources; print(json.dumps(resources.themes()))' > "$1/themes.json"
printf '{"version":"%s","buildId":%s}\n' "$2" "$3" > "$1/build.json"
