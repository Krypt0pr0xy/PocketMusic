# PocketMusic

Macht aus einem Samsung Galaxy S3 (GT-I9300, LineageOS mit Android 7.1.2) einen MP3- und Video-Player, der sich im WLAN über den Browser steuern und befüllen lässt.

**Download:** https://github.com/Krypt0pr0xy/PocketMusic/raw/apk/PocketMusic.apk (Android 5 bis 13)

## Benutzen

1. APK installieren („Unbekannte Quellen“ erlauben) und öffnen.
2. „WLAN-Zugriff“ einschalten, die angezeigte Adresse am PC im Browser öffnen und die PIN eingeben.
3. Musik und Videos hochladen, abspielen und steuern.

Liegt der Ordner auf der microSD, löscht Android ihn beim Deinstallieren der App. Updates behalten alle Dateien.

## Bauen

- Testen: `LC_ALL=C.UTF-8 ./gradlew testDebugUnitTest`
- Bauen und bereitstellen: `scripts/publish-apk.sh` (braucht `keystore.properties` und den Schlüssel, beide liegen nicht im Git)

Einzelheiten: [Spezifikation](docs/SPEC.md). Die Prüfungen am echten Gerät (Abschnitt 12) stehen noch aus.
