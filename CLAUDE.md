# PocketMusic
- Android-App in Java ohne Bibliotheken, Zielgerät Galaxy S3 mit Android 7.1.2. Verhalten: `docs/SPEC.md`.
- Test: `LC_ALL=C.UTF-8 ./gradlew testDebugUnitTest` (mit `SHOTS=<Ordner>` entstehen Bildschirmfotos).
- `linux/`: PC-Version in Python mit mpv, Fenster unter Linux mit GTK/WebKit (`app.py`), unter Windows mit Edge (`windows.py`, `desktop.py`). Sie benutzt `index.html` und die Farben aus `Theme.java` mit, Änderungen dort gelten für beide.
- Nach App-Änderungen Version in `app/build.gradle.kts` erhöhen, committen, pushen, dann `scripts/publish-apk.sh`.
- `keystore.properties` und `keystore/` nie committen und nie neu erzeugen, sonst schlagen Updates fehl.
