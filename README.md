# PocketMusic

Macht aus einem Samsung Galaxy S3 (GT-I9300) einen MP3- und Video-Player, der sich im WLAN über den Browser steuern und befüllen lässt.

## Stand

| Teil | Status |
|---|---|
| Spezifikation | fertig zur Umsetzung: [docs/SPEC.md](docs/SPEC.md) |
| Web-Oberfläche | Entwurf mit Demo-Modus: [index.html](app/src/main/assets/web/index.html) |
| Android-App (Player, Webserver) | noch nicht begonnen |

## Web-Oberfläche ausprobieren

`app/src/main/assets/web/index.html` im Browser öffnen. Als lokale Datei startet sie im Demo-Modus, ohne Handy und ohne Ton.

## Bauen

Es gibt noch kein Gradle-Projekt. Die nötigen Werkzeuge und Einstellungen stehen in der [Spezifikation, Abschnitt 9](docs/SPEC.md#9-build-auf-dem-server).
