# PocketMusic
- Android-App in Java ohne Bibliotheken, Zielgerät Galaxy S3 mit Android 7.1.2. Verhalten: `docs/SPEC.md`.
- Test: `LC_ALL=C.UTF-8 ./gradlew testDebugUnitTest` (mit `SHOTS=<Ordner>` entstehen Bildschirmfotos).
- Nach App-Änderungen Version in `app/build.gradle.kts` erhöhen, committen, pushen, dann `scripts/publish-apk.sh`.
- `keystore.properties` und `keystore/` nie committen und nie neu erzeugen, sonst schlagen Updates fehl.
