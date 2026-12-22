# PocketMusic: Spezifikation

## 1. Ziel

Eine Android-App macht aus dem Galaxy S3 einen reinen Musik- und Videoplayer. Dateien kommen per WLAN über eine Web-Oberfläche auf das Gerät. Dieselbe Oberfläche steuert die Wiedergabe.

**Nicht Teil von Version 1:** Streamingdienste, Cloud, Benutzerkonten, Zugriff aus dem Internet, Umwandeln von Videos, Bearbeiten von Playlists im Browser.

## 2. Zielgerät

| Punkt | Wert |
|---|---|
| Modell | GT-I9300 (noch am Gerät zu bestätigen) |
| Android | 4.3, API 18 (noch am Gerät zu bestätigen) |
| Display | 4,8 Zoll, 720 × 1280 |
| Speicher | intern und microSD |

Mindestversion der App ist API 16 (Android 4.1).

## 3. Bildschirme

Gestaltung: schwarzer Hintergrund (`#000000`), Flächen `#2C2C2C`, Akzent `#5DCAA5`, Text `#EFEFEF`, Nebentext `#B3B3B3`. Tippflächen mindestens 48 dp. Sprache Deutsch.

1. **Startseite:** große Tasten für Musik, Videos und Playlists mit Anzahl. Unten der laufende Titel mit Pause-Taste. Zugang zu „WLAN-Zugriff“.
2. **Musikliste:** Titel, Interpret, Suche. Antippen startet die Liste ab diesem Titel.
3. **Läuft gerade:** Cover, Titel, Interpret, Spulen, Zufall, Zurück, Pause, Weiter, Wiederholen, Favorit.
4. **Videoliste:** Vorschaubild, Name, Länge. Das zuletzt gesehene Video steht oben.
5. **Video:** Querformat, 10 Sekunden vor und zurück, Tastensperre. Bedienelemente verschwinden nach 3 Sekunden, das Display bleibt an.
6. **Playlists:** anlegen, umbenennen, löschen, Titel hinzufügen und entfernen. „Favoriten“ ist fest vorhanden.
7. **WLAN-Zugriff:** Ein/Aus, Adresse, PIN, Taste „Neue PIN“.

## 4. Wiedergabe

- Android-`MediaPlayer` in einem Vordergrunddienst mit Benachrichtigung. Musik läuft bei ausgeschaltetem Display weiter.
- Beim Abziehen des Kopfhörers pausieren (`ACTION_AUDIO_BECOMING_NOISY`).
- Audiofokus beachten: pausieren, wenn eine andere App Ton ausgibt.
- Tasten von Headsets und Bluetooth-Geräten sowie der Sperrbildschirm steuern die Wiedergabe (`RemoteControlClient`, da `MediaSession` erst ab API 21 existiert).
- Die Position in Videos wird gespeichert. Ab 95 % gilt ein Video als gesehen und beginnt wieder von vorn.
- Warteschlange, Titel und Position überstehen einen Neustart. Die App spielt nach dem Start nicht von selbst los.
- Wiederholen gilt für die ganze Liste. Ohne Wiederholen stoppt die Wiedergabe am Listenende.
- Nicht abspielbare Dateien: Meldung zeigen und bei Musik zum nächsten Titel gehen. Nach einem erfolglosen Durchlauf der Liste stoppen.

Empfohlene Formate: MP3, AAC/M4A, FLAC, OGG Vorbis; Video als MP4 mit H.264 und AAC, höchstens 720p. Andere Dateien darf man hochladen, die Wiedergabe ist nicht zugesichert.

## 5. Speicher

- Eigener Ordner `PocketMusic` mit `Music` und `Videos`, auf der microSD, falls beschreibbar, sonst intern.
- Auf Samsung-Geräten liegt die microSD meist unter `/storage/extSdCard`. Die App prüft Schreibbarkeit durch Anlegen einer Testdatei und verlässt sich nicht auf den Pfad.
- FAT32 erlaubt höchstens 4 GB pro Datei. Ein Schreibfehler deswegen muss als verständliche Meldung erscheinen.
- Die App listet nur Dateien aus diesem Ordner. Löschen ist nur dort möglich.

## 6. Webserver

- Port 8080, nur HTTP, nur bei aktivem WLAN. Standardmäßig aus.
- Läuft im Vordergrunddienst mit `WifiLock` und `WakeLock`. Beide werden beim Abschalten freigegeben.
- Schaltet sich nach 15 Minuten ohne Anfrage und ohne laufenden Upload ab. Eine geöffnete Web-Oberfläche fragt sekündlich den Status ab und hält den Server damit an.
- Schlanker eigener Server auf `ServerSocket`. Uploads werden direkt in die Zieldatei gestreamt, nie vollständig in den Arbeitsspeicher oder doppelt auf den Speicher geschrieben.
- Höchstens 8 Verbindungen gleichzeitig, Zeitlimit 30 Sekunden ohne Daten.

### Sicherheit

- PIN mit 6 Ziffern aus `SecureRandom`, sichtbar nur auf dem Handy.
- Jede Anfrage an `/api/` braucht die Kopfzeile `X-Pin`. Geprüft wird vor dem Lesen des Inhalts. Ohne PIN ist nur die Seite selbst (`GET /`) abrufbar.
- Nach 5 falschen PINs sind für 60 Sekunden alle Anmeldungen gesperrt (Status 429).
- Keine CORS-Kopfzeilen senden, damit fremde Webseiten nicht zugreifen können.
- Dateinamen bereinigen: Pfadanteile, Steuerzeichen und `\ / : * ? " < > |` entfernen, führende Punkte entfernen, auf 200 Byte UTF-8 kürzen und die Endung behalten. Ein danach leerer Name ergibt 400. Der Zielpfad muss im App-Ordner liegen.
- Die Verbindung ist unverschlüsselt. Die App weist darauf hin, sie nur im Heim-WLAN zu nutzen.

## 7. Schnittstelle

Antworten sind JSON in UTF-8, außer bei `GET /`. Zeiten in Sekunden, Größen in Byte. Parameter stehen URL-kodiert in der Adresse.

| Anfrage | Zweck | Erfolg |
|---|---|---|
| `GET /` | Web-Oberfläche aus den Assets | 200, HTML |
| `GET /api/status` | Zustand des Players | 200 |
| `POST /api/control?cmd=…&value=…` | Steuern | 204 |
| `GET /api/files` | Alle Dateien | 200 |
| `PUT /api/upload?name=…` | Hochladen, Dateiinhalt als Body | 201, leeres Objekt `{}` |
| `DELETE /api/files?id=…` | Datei löschen | 204 |

**Status**

```json
{"title":"Titel 1","playing":true,"pos":96,"dur":240,"vol":8,"volMax":15,"shuffle":false,"repeat":false,"free":9400000000}
```

Ohne ausgewählten Titel ist `title` leer, `pos` und `dur` sind 0.

**Dateien**

```json
[{"id":"a1b2","name":"Titel 1.mp3","type":"audio","size":7200000}]
```

`type` ist `audio` oder `video`. `id` ist eine undurchsichtige Kennung und nie ein Pfad.

**Befehle für `cmd`**

| Befehl | `value` |
|---|---|
| `toggle`, `prev`, `next` | leer |
| `shuffle`, `repeat` | leer, schaltet um |
| `seek` | Position in Sekunden |
| `volume` | 0 bis `volMax` |
| `play` | `id` der Datei; Videos öffnen den Videobildschirm |

**Upload**

- `Content-Length` ist Pflicht.
- Vor dem Schreiben freien Platz prüfen, 50 MB Reserve lassen.
- In `<name>.part` schreiben und erst nach vollständigem Empfang umbenennen. Abgebrochene Uploads und beim Start gefundene `.part`-Dateien löschen.
- Existiert der Name schon, ` (2)`, ` (3)` usw. anhängen. Nie überschreiben.
- Erlaubte Endungen: mp3, m4a, aac, flac, ogg, wav, mp4, m4v, 3gp, mkv, webm.

**Fehler**

| Status | Bedeutung |
|---|---|
| 400 | Parameter fehlt oder ist ungültig |
| 401 | PIN fehlt oder ist falsch |
| 404 | Datei oder Adresse unbekannt |
| 411 | `Content-Length` fehlt |
| 415 | Dateityp nicht erlaubt |
| 429 | Zu viele falsche PINs |
| 507 | Speicher voll |

Wird die laufende Datei gelöscht, stoppt die Wiedergabe zuerst.

## 8. Web-Oberfläche

Liegt in `app/src/main/assets/web/index.html`: eine Datei ohne externe Abhängigkeiten. Vorhanden sind PIN-Abfrage, Steuerung, Upload mit Fortschritt, Dateiliste und Löschen mit Rückfrage. In der Demo getestet sind Steuerung, Upload-Ablauf und Dateiliste. Löschen, PIN-Abfrage und das Zusammenspiel mit einem echten Server sind ungetestet.

Noch anzupassen: Seitenname „S3 Player“ in „PocketMusic“ ändern und für 415 und 429 verständliche Meldungen ergänzen.

## 9. Build auf dem Server

| Punkt | Vorgabe |
|---|---|
| Sprache | Java 8 Sprachniveau |
| JDK | 17 |
| Android Gradle Plugin | 8.7.x mit Gradle 8.9, über den Gradle Wrapper festgelegt |
| `compileSdk` | 34 |
| `minSdk` / `targetSdk` | 16 / 18 |
| Paketname | `de.pocketmusic.app` (Vorschlag) |

- Keine AndroidX-Bibliotheken: Aktuelle Versionen unterstützen so alte Android-Versionen nicht mehr. Nur das Android-Framework verwenden.
- APIs oberhalb von API 16 nur hinter einer Versionsprüfung nutzen. Lint-Regel `NewApi` als Fehler behandeln.
- `targetSdk` 18 ist Absicht, da die App nicht in den Play Store kommt. Dafür die Lint-Regel `ExpiredTargetSdkVersion` abschalten.
- Die APK braucht eine v1-Signatur (JAR). Android vor Version 7 kennt v2 nicht.
- Signaturschlüssel und Passwörter nie ins Repo legen.
- Benötigte SDK-Pakete: `platforms;android-34`, `build-tools;34.0.0`, `platform-tools`. Die Android-SDK-Lizenz muss auf dem Server akzeptiert werden.

Ergebnis von `./gradlew assembleDebug`: `app/build/outputs/apk/debug/app-debug.apk`. Installation über `adb install -r` oder durch Kopieren auf das Handy, wenn „Unbekannte Quellen“ erlaubt ist.

**Berechtigungen:** `INTERNET`, `ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `WRITE_EXTERNAL_STORAGE`.

## 10. Startbildschirm-Modus

Die App meldet sich zusätzlich als Startbildschirm an (`CATEGORY_HOME`). Android fragt beim Drücken der Home-Taste, welche App es verwenden soll. Die Android-Einstellungen müssen aus der App erreichbar bleiben.

## 11. Reihenfolge der Umsetzung

1. Projektgerüst, das auf dem S3 startet
2. Speicher, Musikliste und Musikwiedergabe im Hintergrund
3. Webserver mit PIN, Dateiliste und Upload
4. Steuerung über den Browser
5. Videoliste und Videowiedergabe
6. Playlists, Favoriten und Startbildschirm-Modus

## 12. Abnahme

Auf dem echten Gerät zu prüfen:

- [ ] Musik läuft 30 Minuten bei ausgeschaltetem Display ohne Unterbrechung.
- [ ] Kopfhörer abziehen pausiert die Wiedergabe.
- [ ] Ein H.264-Video in 720p läuft flüssig und setzt an der alten Stelle fort.
- [ ] Ein Upload mit 1 GB kommt mit identischer Prüfsumme an, während Musik läuft.
- [ ] Ein abgebrochener Upload hinterlässt keine Datei.
- [ ] Namen wie `../../test.mp3` landen im App-Ordner.
- [ ] Ohne oder mit falscher PIN liefert jede `/api/`-Adresse 401, nach 5 Versuchen 429.
- [ ] Alle Tasten der Web-Oberfläche wirken innerhalb von 2 Sekunden.
- [ ] Der Server schaltet sich nach 15 Minuten ohne Nutzung ab.
- [ ] Nach einem Neustart sind Warteschlange und Position noch da.

## 13. Offene Punkte

- Genaues Modell und Android-Version am Gerät ablesen (Einstellungen → Geräteinformationen).
- Betriebssystem des Build-Servers.
