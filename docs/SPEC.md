# PocketMusic: Spezifikation

## 1. Ziel

Eine Android-App macht aus dem Galaxy S3 einen reinen Musik- und Videoplayer. Dateien kommen per WLAN über eine Web-Oberfläche auf das Gerät. Dieselbe Oberfläche steuert die Wiedergabe.

**Nicht Teil von Version 1:** Streamingdienste, Cloud, Benutzerkonten, Zugriff aus dem Internet, Umwandeln von Videos.

## 2. Zielgerät

| Punkt | Wert |
|---|---|
| Modell | GT-I9300 |
| Android | 7.1.2, API 25 (LineageOS) |
| Display | 4,8 Zoll, 720 × 1280 |
| Speicher | intern und microSD |

Mindestversion der App ist API 21 (Android 5.0).

## 3. Bildschirme

Gestaltung: Stile wie in den anderen Pocket-Apps (Standard, Kontrast, Feuilleton, Magazin, Terminal), jeweils hell und dunkel, siehe `Theme.java`. Voreinstellung ist Standard dunkel. Der Aufbau folgt bekannten Musik-Apps: unten eine feste Leiste (Start, Suche, Bibliothek, Gemeinsam), darüber der laufende Titel (`Mini.java`), flache Listen mit Covern und ⋮, Playlists und Alben mit großem Kopf (`Header.java`). „Läuft gerade“ und Playlist-Seiten nehmen die Farbe des Covers an. Eckige Stile behalten eckige Knöpfe, Kontrast die farbige Kopfzeile, Terminal und Feuilleton Linien. Cover lädt `Art.java` im Hintergrund und merkt sie verkleinert im Cache-Ordner; ohne Cover steht ein Farbverlauf passend zum Namen.

1. **Start:** Auswahlknöpfe (Podcasts, Radio, Videos, Importieren, Downloads, WLAN-Zugriff), Schnellzugriff auf Favoriten und Playlists, Reihen zum Durchblättern (zuletzt gehört, neu, Interpreten, meistgespielt, Podcasts, Sender). Unten die Speicheranzeige (`Storage.java`, auch in Einstellungen und Downloads): frei, gesamt und was Musik, Podcasts, Videos und Anderes belegen; unter 500 MB rot.
2. **Bibliothek:** Titel, Playlists, Interpreten, Alben (Kacheln), geladene Podcast-Folgen und Ordner, mit Suche und Sortierung. Antippen startet die Liste ab diesem Titel. ⋮ öffnet die Aktionen, langes Drücken wählt mehrere Titel aus (als Nächstes spielen, Warteschlange, Playlist, bearbeiten, teilen, löschen).
3. **Läuft gerade:** Cover, Titel, Interpret, Favorit, Spulen, Zufall, Zurück, Pause, Weiter, Wiederholen (alle, einen). Darunter Einschlaf-Timer, Songtext, Gemeinsam, Teilen, Warteschlange; unter ⋮ Geschwindigkeit (ab Android 6), Equalizer, Bearbeiten. Seitlich wischen wechselt den Titel, nach unten wischen schließt.
4. **Videoliste:** Vorschaubild, Name, Länge. Das zuletzt gesehene Video steht oben.
5. **Video:** Querformat, 10 Sekunden vor und zurück, Tastensperre. Bedienelemente verschwinden nach 3 Sekunden, das Display bleibt an.
6. **Playlists:** anlegen, umbenennen, löschen, Titel hinzufügen und entfernen. „Favoriten“ ist fest vorhanden. Reihenfolge am Griff rechts mit dem Finger ändern (`DragList`), ebenso in der Warteschlange. Automatische Listen: Dein Mix (jeden Tag anders, aus Meistgehörtem und Ähnlichem), neu, zuletzt gehört, meistgespielt, lange nicht gehört (30 Tage). „Ähnliche Lieder spielen“ wählt nach Interpret, Stil, Album, Ordner und gemeinsamen Playlists.
7. **WLAN-Zugriff:** Ein/Aus, Adresse, PIN, Taste „Neue PIN“.
8. **Einstellungen:** Design, Helligkeit, automatische Update-Suche, Update-Suche von Hand, Android-Einstellungen.
9. **Downloads:** Link einfügen oder aus dem Browser teilen, Liste mit Fortschritt. Geladen werden direkte Dateilinks, in Seiten eingebettete Dateien die neueste Folge eines Podcast-Feeds und Audiobeiträge von srf.ch (`Srf.java`: Kennung aus der Seite, Datei aus der Schnittstelle `il.srgssr.ch`; bei mehreren Beiträgen der erste, Gesperrtes und noch nicht Veröffentlichtes nicht). „Anhören“ spielt den Link direkt, ohne zu laden. Portale mit eigenem Player (YouTube, Spotify) gehen nicht.
10. **Suche:** eigene Musik beim Tippen, dazu Online-Lieder (Audius), Podcasts, Radio und freie Werke im Internet Archive (nur Creative Commons oder gemeinfrei). Dateien einzeln oder zusammen laden.
11. **Radio:** Sendersuche über radio-browser.info oder eigene Adresse. Das Herz in den Listen, bei „Läuft gerade“ und im Auto nimmt Sender in die Favoriten auf; sie stehen auf „Start“, im Auto und beim Wecker zur Wahl. Aufnehmen (`Recorder`) speichert den Sender unverändert in `Music/Aufnahmen`, höchstens 4 Stunden und nur bei direkten MP3-, AAC- und Ogg-Sendern; reißt die Verbindung ab, bleibt das bisher Aufgenommene.
12. **Podcasts:** Suche über Apple Podcasts und die Radiosendungen von SRF (z. B. Maloney, hat keinen Feed; Folgen über `il.srgssr.ch`, siehe `Srf.java`) oder Feed-Adresse, abonnieren. Antippen hört direkt, der Pfeil rechts lädt die Folge und zeigt den Fortschritt. Auf Wunsch lädt die App neue Folgen beim Öffnen selbst (nur WLAN, höchstens alle 6 Stunden, höchstens drei je Podcast). Gehörte Folgen sind markiert (langes Drücken ändert es) und werden auf Wunsch gelöscht. Bei Folgen und langen Titeln zeigt „Läuft gerade“ statt Zufall und Wiederholen 15 Sekunden zurück und 30 Sekunden vor. Geladene Folgen liegen in `Music/Podcasts` und zählen nicht zu „Alle Titel“.
13. **Importieren:** „Musik auf dem Handy finden“ zeigt alle Lieder des Handys (ab 30 Sekunden, ohne schon Vorhandenes), sortierbar nach Titel, Interpret, Album, Ordner und Datum. Die Auswahl wird kopiert, auf Wunsch in Ordner nach Interpret und Album und in eine Playlist. Dafür fragt Android nach dem Zugriff auf Musik. Dateien oder ganze Ordner gehen auch über die Android-Dateiauswahl, ohne Berechtigung.
14. **Songtext und Untertitel:** `.lrc` neben der Musikdatei, `.srt` oder `.vtt` neben dem Video, jeweils mit gleichem Namen. Songtexte holt die App auf Knopfdruck auch von lrclib.net.
15. **Gemeinsam hören:** Runde starten (QR-Code, Code, Gäste) oder suchen und beitreten. Gäste sehen Titel und Warteschlange, geben Lieder dazu und gleichen den Ton für Bluetooth-Kopfhörer ab.
16. **Teilen:** Lieder über das Teilen-Menü von Android. Playlists als ZIP-Datei mit den Liedern und `playlist.json` (PocketMusic legt sie beim Empfänger wieder an), als einzelne Lieder oder als Text. Empfangene Musik wird erst nach Bestätigung gespeichert, siehe `Share.java`.
17. **Lieder sortieren** (`SortActivity`, `Sorter`, `Catalog`): liest „Interpret - Titel“ aus Titeln und Dateinamen, fasst Schreibweisen zusammen (acdcVEVO, ACDC, AC/DC), entfernt Zusätze wie „(Official Video)“ und zeigt das Ergebnis je Interpret zum Ändern und Abwählen. Danach legt die App die Dateien auf Wunsch in Ordner je Interpret (oder Interpret und Album); Playlists, Cover, Zählung, Songtexte und die laufende Wiedergabe ziehen mit um. Fehlende Alben, Cover und Stile kommen auf Wunsch von der iTunes-Suche (gesendet werden Interpret und Titel, höchstens 20 Anfragen je Minute); Studioalben gehen vor Samplern. Der letzte Lauf lässt sich zurücknehmen. Neue Lieder sortiert die App auf Wunsch beim Öffnen selbst, nicht während WLAN-Zugriff, Import oder Download.
18. **Aufräumen** (`CleanActivity`): doppelte Lieder (gleicher Interpret und Titel nach `Sorter`, höchstens 3 Sekunden Unterschied; die größte Datei bleibt und ersetzt die anderen in Playlists), die 100 größten Dateien und gehörte Podcast-Folgen. Gelöscht wird erst nach Rückfrage.
19. **Wecker** (`Alarm`, `AlarmActivity`, `RingActivity`): eine Weckzeit mit Wochentagen oder einmalig, spielt eine Playlist oder einen Sender und wird in 40 Sekunden lauter. Ist nach 25 Sekunden nichts zu hören, klingelt der Weckton des Handys. Schlummern 10 Minuten, Bedienung auch über dem Sperrbildschirm. Gestellt über `setAlarmClock`, nach Neustart, Update und Zeitumstellung neu.
20. **Jahresrückblick** (`RecapActivity`): Hörzeit, meistgehörte Lieder und Interpreten je Jahr, als Bild teilbar. Gezählt wird nur auf dem Handy (`Stats`).
21. **Sicherung** (`Backup`, in den Einstellungen): ZIP-Datei mit Playlists, Sendern, Abos, eigenen Angaben, Covern, Zählung und Einstellungen, ohne Musik, PIN und PC-Kopplung. Beim Zurückholen findet die App Lieder über Name und Größe wieder, auch in anderen Ordnern. Eine unlesbare Datei ändert nichts.
22. **Für dich** (`DiscoverActivity`, `StyleActivity`, `Discover`, `Audius`): Lieder von audius.co (freie Schnittstelle, kein Schlüssel) und Sender von radio-browser.info nach 31 Stilen. Reihen: Online-Mix, die passendsten Stile, ähnliche Künstler zu Gemochtem, Sender. Gewichtung aus gewählten Stilen, Herzen, online Gehörtem und der eigenen Musik, jeden Tag anders gemischt; alles bleibt auf dem Handy. Höchstens drei Lieder je Künstler, 1 bis 15 Minuten, Künstler lassen sich ausblenden. Diese Lieder verhalten sich wie eigene (Warteschlange, Überblenden), lassen sich aber nicht laden; das nächste wird erst 30 Sekunden vorher verbunden. Ohne Internet hält die Wiedergabe nach drei Fehlern an.

Dazu ein Widget für den Startbildschirm. Bearbeitete Angaben und Cover speichert die App bei sich, die Dateien bleiben unverändert.

**Android Auto:** `CarService` liefert die Auswahl (Musik, Playlists, Radio, Podcasts), gesteuert wird über die `MediaSession`, auch per Sprache. Schlüssel der Listen: siehe `Lists.java`. Weil die App nicht aus dem Play Store kommt, muss in Android Auto unter den Entwicklereinstellungen „Unbekannte Quellen“ eingeschaltet sein.

**Drehen:** Alle Seiten drehen sich mit, wenn das automatische Drehen in Android an ist, und behalten dabei Eingaben und Auswahl. Im Querformat steht die Leiste mit den vier Bereichen links; Suchfelder und Tasten stehen neben der Liste, das Cover neben den Tasten. Nur der klingelnde Wecker bleibt hochkant, Videos bleiben quer.

## 4. Wiedergabe

- Android-`MediaPlayer` in einem Vordergrunddienst mit Benachrichtigung. Musik läuft bei ausgeschaltetem Display weiter.
- Beim Abziehen des Kopfhörers pausieren (`ACTION_AUDIO_BECOMING_NOISY`).
- Audiofokus beachten: pausieren, wenn eine andere App Ton ausgibt.
- Tasten von Headsets und Bluetooth-Geräten sowie der Sperrbildschirm steuern die Wiedergabe (`MediaSession`).
- Die Position in Videos wird gespeichert. Ab 95 % gilt ein Video als gesehen und beginnt wieder von vorn.
- Warteschlange, Titel und Position überstehen einen Neustart. Die App spielt nach dem Start nicht von selbst los.
- Der nächste Titel wird vorbereitet und startet ohne Pause, mit Überblendung: In den letzten 6 Sekunden (einstellbar: aus, 3, 6 oder 10) wird der Titel leiser und der nächste lauter, zusammen gleich laut. Ohne Überblendung bei Podcasts, langen Aufnahmen, sehr kurzen Stücken und beim gemeinsamen Hören.
- Gleiche Lautstärke (`Loudness`, abschaltbar, zu Beginn aus): misst sechs Stellen je Lied im Hintergrund und spielt lautere Lieder leiser, Ziel -17 dBFS, höchstens 12 dB. Leise Lieder werden nicht angehoben.
- Bei Titeln ab 15 Minuten merkt sich die App die Stelle.
- Ohne Wiederholen stoppt die Wiedergabe am Listenende.
- Nicht abspielbare Dateien: Meldung zeigen und bei Musik zum nächsten Titel gehen. Nach einem erfolglosen Durchlauf der Liste stoppen.

Empfohlene Formate: MP3, AAC/M4A, FLAC, OGG Vorbis; Video als MP4 mit H.264 und AAC, höchstens 720p. Andere Dateien darf man hochladen, die Wiedergabe ist nicht zugesichert.

## 5. Speicher

- Eigener Ordner `PocketMusic` mit `Music` und `Videos`, auf der microSD, falls beschreibbar, sonst intern.
- Auf der microSD ist seit Android 4.4 nur `Android/data/de.pocketmusic.app/files` beschreibbar. Beim Deinstallieren löscht Android diesen Ordner. Die App prüft Schreibbarkeit durch Anlegen einer Testdatei und verlässt sich nicht auf den Pfad.
- FAT32 erlaubt höchstens 4 GB pro Datei. Ein Schreibfehler deswegen muss als verständliche Meldung erscheinen.
- Die App listet nur Dateien aus diesem Ordner. Löschen ist nur dort möglich, im Browser und in der App (Titel oder Video lange drücken, oder in „Läuft gerade“), immer mit Rückfrage.

## 6. Webserver

- Port 8080, nur HTTP, nur bei aktivem WLAN. Standardmäßig aus.
- Läuft im Vordergrunddienst mit `WifiLock` und `WakeLock`. Beide werden beim Abschalten freigegeben.
- Schaltet sich nach 15 Minuten ohne Anfrage und ohne laufenden Upload ab. Eine geöffnete Web-Oberfläche fragt sekündlich den Status ab und hält den Server damit an.
- Schlanker eigener Server auf `ServerSocket`. Uploads werden direkt in die Zieldatei gestreamt, nie vollständig in den Arbeitsspeicher oder doppelt auf den Speicher geschrieben.
- Läuft auch, wenn das Handy selbst der Hotspot ist.
- Höchstens 48 Verbindungen gleichzeitig, Zeitlimit 30 Sekunden ohne Daten.

### Sicherheit

- PIN mit 6 Ziffern aus `SecureRandom`, sichtbar nur auf dem Handy.
- Jede Anfrage an `/api/` braucht die Kopfzeile `X-Pin`. Geprüft wird vor dem Lesen des Inhalts. Ohne PIN sind nur die Seite selbst (`GET /`) und, solange eine Runde läuft, „Gemeinsam hören“ (`/p/<Code>/`) abrufbar.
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
| `GET /api/playlists` | Playlists und automatische Listen: `[{key,name,items:[{id,name,artist}],fixed,auto}]` | 200 |
| `POST /api/playlist?cmd=…&name=…` | `create`, `delete`, `rename` (`to`), `add`, `remove`, `up`, `down` (`id`) | 204 |
| `POST /api/ticket?id=…` | Link `{url}` zum Herunterladen, gilt einmal und eine Minute | 201 |
| `GET /download/…` | Datei über diesen Link, ohne PIN | 200 |
| `POST /api/download?url=…` | Link laden, Fortschritt steht unter `downloads` im Status | 201 |
| `GET /api/search?q=…&type=audio` | Freie Musik (`audio`) oder Videos (`video`) im Internet Archive suchen: `[{id,title,creator,license}]` | 200 |
| `GET /api/search/item?id=…` | Dateien eines Fundes: `[{title,url,size,dur}]`, laden über `/api/download` | 200 |
| `DELETE /api/download?id=…` | Download abbrechen oder ausblenden | 204 |

**Status**

```json
{"title":"Titel 1","playing":true,"pos":96,"dur":240,"vol":8,"volMax":15,"shuffle":false,"repeat":false,"repeatOne":false,"free":9400000000,"theme":{"--bg":"#000000"},"downloads":[{"id":1,"name":"Folge 1.mp3","state":"run","got":5,"size":10,"error":""}]}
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

### Gemeinsam hören

Dezentral: nur die Handys untereinander, im selben WLAN oder im Hotspot eines Handys, ohne Internet und ohne fremden Server. `Party` ist der Gastgeber, `Guest` der Gast in der App, `assets/web/party.html` der Gast im Browser.

Alles liegt unter `/p/<Code>/`. Der Code hat 6 Ziffern, gilt nur für diese Runde und erlaubt keine Verwaltung. Nach 10 falschen Codes ist die Adresse des Anfragenden 60 Sekunden gesperrt.

| Anfrage | Antwort |
|---|---|
| `GET /p/<Code>` | Seite für Gäste ohne App |
| `GET time` | `{t}`: Uhr des Gastgebers in ms |
| `GET state?rev=&guest=&name=` | Titel, Position `pos` zur Uhrzeit `at`, Tempo, nächster Titel, Warteschlange (40 Titel, `by` = Gast). Antwortet bei einer Änderung, spätestens nach 3 Sekunden |
| `GET file/<id>` | Datei, nur vom laufenden und den nächsten Titeln |
| `GET songs` | Musik des Gastgebers |
| `POST wish?id=&name=` | Lied des Gastgebers in die Warteschlange, 409 wenn es schon ansteht |
| `PUT upload?file=&name=` | Lied vom Gast, höchstens 500 MB, 200 je Runde |
| `POST vote?id=&guest=` | Stimme geben oder zurücknehmen, 409 wenn Abstimmen aus ist |
| `GET leave?guest=` | abmelden |

- **Steuerung:** nur der Gastgeber. Wünsche kommen der Reihe nach direkt hinter den laufenden Titel.
- **Abstimmen** (schaltet der Gastgeber ein, voreingestellt aus): meiste Stimmen zuerst, bei Gleichstand bleibt die Reihenfolge. In den letzten 15 Sekunden eines Titels wird nicht mehr umsortiert, weil der nächste schon überall geladen ist.
- **Orchester** (schaltet der Gastgeber ein): Jedes Handy spielt links, rechts, Bass, Höhen oder alles. Verteilt wird abwechselnd rechts und links, jeder kann seine Rolle ändern. Bass und Höhen trennt in der App der Equalizer des Handys bei 250 Hz, im Browser ein Filter.
- **Takt:** Der Gast misst den Unterschied der Uhren (schnellste von 8 Messungen, alle 30 Sekunden) und lädt jede Datei ganz. Über 350 ms Abweichung springt er, darunter gleicht er mit höchstens 4 % Tempo aus. Vor Android 6 springt er ab 100 ms.
- **Suche:** UDP-Rundruf auf Port 8082, die Antwort nennt Name und Port, nie den Code.
- **Aufräumen:** Geladene Lieder liegen im Cache und werden am Ende der Runde und beim App-Start gelöscht.
- Radio und Podcast-Streams öffnet jeder Gast selbst, dafür braucht er Internet; Radio läuft nicht im Takt. Videos werden nicht geteilt.

### Abgleich mit dem PC und Weiterhören

Die Linux-Version koppelt sich einmal mit Adresse und PIN (`POST /api/pair?name=` → `{token, id, name}`). Danach schickt sie bei `/sync/…` die Kopfzeile `X-Token`; der Schlüssel gilt nur dort, eine neue Kopplung ersetzt die alte. Ist die Adresse neu, sucht der PC das Handy per UDP-Rundruf (`PocketMusic-Sync?`, Port 8082).

| Anfrage | Antwort |
|---|---|
| `POST /sync/state?pc=` | tauscht alle 3 Sekunden aus, was auf beiden Geräten läuft; `pause: true` hält den PC an |
| `POST /sync/pause` | hält das Handy an |
| `GET /sync/files`, `GET /sync/file?id=`, `PUT /sync/file?dir=&name=` | Liste, holen, schicken |

- Verglichen wird nach Name (ohne „ (2)“) und Größe, der Ordner ist egal. Podcasts und Videos zählen nicht.
- Es wird nur kopiert, nie gelöscht. Der PC merkt sich, was schon auf beiden war, deshalb kommt Gelöschtes nicht zurück.
- Nach dem Koppeln steht zuerst nur da, was übertragen würde. „Automatisch“ vergleicht jede Minute.
- Ist ein PC gekoppelt, schaltet sich der Webserver beim Öffnen der App im WLAN selbst ein und 15 Minuten nach der letzten Nutzung aus.

## 8. Web-Oberfläche

Liegt in `app/src/main/assets/web/index.html`: eine Datei ohne externe Abhängigkeiten. Vorhanden sind PIN-Abfrage, Steuerung, Upload mit Fortschritt, Dateiliste und Löschen mit Rückfrage. Der Server ist mit automatischen Tests geprüft (`AppTest`), das Zusammenspiel mit dem Browser am Gerät steht noch aus.

## 9. Build auf dem Server

| Punkt | Vorgabe |
|---|---|
| Sprache | Java 8 Sprachniveau |
| JDK | 17 oder 21 |
| Android Gradle Plugin | 8.6.1 mit Gradle 8.9, über den Gradle Wrapper festgelegt |
| `compileSdk` | 35 |
| `minSdk` / `targetSdk` | 21 / 34 |
| Paketname | `de.pocketmusic.app` |

- Keine AndroidX-Bibliotheken: Nur das Android-Framework verwenden.
- APIs oberhalb von API 21 nur hinter einer Versionsprüfung nutzen. Lint-Regel `NewApi` als Fehler behandeln.
- `targetSdk` 34, damit sich die App auch auf aktuellen Handys installieren lässt (Play Protect blockiert alte Werte). Ab Android 10 liegen die Dateien immer im Ordner der App.
- Die APK trägt v1- und v2-Signatur.
- Signaturschlüssel und Passwörter nie ins Repo legen.
- Benötigte SDK-Pakete: `platforms;android-35`, `build-tools;35.0.0`, `platform-tools`. Die Android-SDK-Lizenz muss auf dem Server akzeptiert werden.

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

## 13. PC-Version (Linux und Windows)

- Fenster mit zwei Ansichten: „Dieser PC“ spielt die Musik- und Videoordner des Benutzers über mpv ab, „Handy“ öffnet die Web-Oberfläche des Handys.
- „Dieser PC“ benutzt dieselbe Seite und Schnittstelle (Abschnitt 7) über einen Server, der nur lokal erreichbar ist und bei jedem Start einen neuen Zugangsschlüssel bekommt.
- Hinzugefügte Dateien werden in den Musik- oder Videoordner kopiert, gelöschte landen im Papierkorb.
- Pakete: `.deb`, `.pkg.tar.zst` und `PocketMusic-Setup.exe`. Neue Versionen werden angezeigt, installiert wird von Hand.

### Windows

- Ab Windows 10 (64 Bit). Der Installer braucht keinen Administrator und bringt Python und mpv mit; Musik und Einstellungen bleiben beim Deinstallieren.
- Das Fenster ist Edge (sonst Chrome) im App-Modus mit eigenem Profil, ohne beide der normale Browser. Sind alle Fenster zu, endet die App: sofort, im normalen Browser nach 150 Sekunden ohne Anfrage.
- Den Zugangsschlüssel bekommt die Seite über eine Adresse, die nur einmal gilt. Ein zweiter Start öffnet ein weiteres Fenster der laufenden App.
- Design, Update und „Handy steuern“ stehen unten in der Seite. Das Handy öffnet sich in einem eigenen Fenster.
- `GET /api/desktop` liefert `{styles, modes, style, mode, phone, version, update}`, `POST /api/desktop?cmd=style|mode|phone|update&value=` ändert oder öffnet, `POST /api/window` öffnet ein Fenster. Ohne Windows-Kopfzeile antworten beide mit 404.
