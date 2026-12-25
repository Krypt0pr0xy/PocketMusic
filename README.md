# PocketMusic

Macht aus einem Samsung Galaxy S3 (GT-I9300, LineageOS mit Android 7.1.2) einen MP3- und Video-Player, der sich im WLAN über den Browser steuern und befüllen lässt.

**Download:** https://github.com/Krypt0pr0xy/PocketMusic/raw/apk/PocketMusic.apk (ab Android 5)

**PC (Linux):** Player für die eigene Musik- und Videosammlung, der sich auch mit dem Handy verbindet.

- Debian 12+, Ubuntu 22.04+, Mint: [PocketMusic.deb](https://github.com/Krypt0pr0xy/PocketMusic/raw/apk/PocketMusic.deb), dann `sudo apt install ./PocketMusic.deb`
- Arch, Manjaro: [PocketMusic.pkg.tar.zst](https://github.com/Krypt0pr0xy/PocketMusic/raw/apk/PocketMusic.pkg.tar.zst), dann `sudo pacman -U PocketMusic.pkg.tar.zst`

## Benutzen

1. APK installieren („Unbekannte Quellen“ erlauben) und öffnen.
2. „WLAN-Zugriff“ einschalten, die angezeigte Adresse am PC im Browser öffnen und die PIN eingeben.
3. Musik und Videos hochladen, abspielen und steuern.
4. Unter „Suche“ Podcasts (z. B. Maloney), Radio und freie Musik finden; der Pfeil neben einer Podcast-Folge lädt sie. Oder unter „Downloads“ einen Link einfügen, auch zu einem Audiobeitrag auf srf.ch (z. B. Maloney). Geht auch über „Teilen“ im Browser.

**Gemeinsam hören, ohne Internet:** Alle gehen ins selbe WLAN oder in den Hotspot eines Handys. Einer tippt auf „Gemeinsam hören“ und „Runde starten“, die anderen suchen die Runde in der App oder scannen den QR-Code (geht auch ohne App im Browser). Gäste können Lieder dazugeben, auch vom eigenen Handy.

Der Gastgeber kann die Gäste abstimmen lassen, was als Nächstes kommt, und im „Orchester“ mehrere Handys zu einer Anlage machen (links, rechts, Bass, Höhen).

**Musik übernehmen:** „Importieren“ → „Musik auf dem Handy finden“ zeigt alles, was schon auf dem Handy liegt, zum Sortieren und Auswählen.

**Lieder sortieren:** Bibliothek → Sternsymbol. Fasst alle Lieder eines Interpreten zusammen, auch bei Namen wie „acdcVEVO“, holt Alben und Cover und legt die Dateien in Ordner.

**Außerdem auf „Start“ (oben schieben):** Aufräumen (doppelte Lieder, große Dateien), Wecker mit Musik oder Radio und der Jahresrückblick. In den Einstellungen: gleiche Lautstärke und Sicherung für ein neues Handy. Radio aufnehmen: roter Punkt bei „Läuft gerade“.

**Mit dem PC abgleichen:** Am Handy „WLAN-Zugriff“ einschalten, in der Linux-Version unter „Mit dem Handy abgleichen“ Adresse und PIN eingeben. Danach lässt sich ein Lied auch auf dem anderen Gerät an derselben Stelle weiterhören.

**Teilen:** Lieder lange drücken → „Aktionen“ → „Teilen“, Playlists über das Symbol oben rechts.

**Android Auto:** In der Android-Auto-App ganz unten mehrmals auf die Version tippen, dann im Menü oben rechts „Entwicklereinstellungen“ öffnen und „Unbekannte Quellen“ einschalten. Danach erscheint PocketMusic im Auto.

Playlists im Browser, Radio, Podcasts, Import, Songtexte, Equalizer, Einschlaf-Timer und Widget gibt es in der Android-App, nicht in der Linux-Version.

Liegt der Ordner auf der microSD, löscht Android ihn beim Deinstallieren der App. Updates behalten alle Dateien.

## Bauen

- Testen: `LC_ALL=C.UTF-8 ./gradlew testDebugUnitTest`
- Linux-Version testen (mit mpv und ffmpeg auch die Wiedergabe): `python3 -m unittest discover linux/tests`
- Nur Linux-Pakete bauen: `scripts/build-linux.sh`
- Bauen und bereitstellen: `scripts/publish-apk.sh` (braucht `keystore.properties` und den Schlüssel, beide liegen nicht im Git)

Einzelheiten: [Spezifikation](docs/SPEC.md). Die Prüfungen am echten Gerät (Abschnitt 12) stehen noch aus.
