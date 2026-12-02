# Komet

Chat-App für Android, die ein Sprachmodell lokal auf dem Gerät ausführt – offline, ohne Konto, ohne Backend. Gebaut für ein Galaxy S24, läuft aber auf jedem Gerät mit Android 9+, arm64 und mindestens 8 GB RAM.

## Was drin ist

- **Zwei lokale Modelle**: Gemma 4 E2B („Fast", 2,6 GB) und Gemma 4 E4B („Stark", 3,7 GB), beide über LiteRT-LM mit GPU-Backend und Vision.
- **Bild-Input**: Kamera oder Galerie, EXIF-korrekt gedreht, auf 896 px verkleinert, als PNG an das Modell.
- **Streaming** mit Stop und Neu-Generieren, Verlauf in Room.
- **Connection-Markt**: zusätzlich zu den lokalen Modellen beliebige OpenAI-kompatible Endpoints (xAI, OpenRouter, Ollama, LM Studio) inkl. Test-Button.
- **Modell-Download** als Vordergrund-Service, fortsetzbar, mit Größen- und SHA-256-Prüfung.
- **Diagnose**: Geräte-Report, Selbsttest (TTFT, tok/s), Ringpuffer-Log zum Teilen.

## Bauen

Voraussetzungen: JDK 17 und Android SDK 35 (Platform + Build-Tools). Gradle muss **nicht** installiert werden – der mitgelieferte Wrapper lädt Gradle 8.11.1 beim ersten Aufruf selbst herunter (ca. 130 MB, landet in `~/.gradle/wrapper/dists`).

```bash
export JAVA_HOME=/pfad/zu/jdk17
export ANDROID_HOME=/pfad/zu/android-sdk
./gradlew :app:assembleDebug
```

Unter Windows: `gradlew.bat :app:assembleDebug`.

`local.properties` mit `sdk.dir=…` anlegen (nicht eingecheckt) – oder `ANDROID_HOME` gesetzt lassen. Die Debug-APK landet unter `app/build/outputs/apk/debug/app-debug.apk`.

Mitgeliefert: `gradlew`, `gradlew.bat` und `gradle/wrapper/` (Jar + `gradle-wrapper.properties` mit Distributions-URL und SHA-256-Summe). Wenn du die Gradle-Version anhebst, danach `./gradlew wrapper --gradle-version <version>` aufrufen, damit Skripte und Jar dazu passen.

## Modell-Dateien

Die `.litertlm`-Bundles werden beim ersten Start in der App geladen (2,6 GB bzw. 3,7 GB) und gegen die in `ModelCatalog.kt` hinterlegte SHA-256 geprüft. Nichts davon liegt im Repo.

## Datenschutz

Alles bleibt auf dem Gerät: keine Analytics, kein Crash-Reporting, kein Konto. API-Keys für Remote-Endpoints liegen AES-GCM-verschlüsselt hinter einem Keystore-Schlüssel.

## Lizenz

Code steht unter der MIT-Lizenz, siehe [`LICENSE`](LICENSE). Die Gemma-Modelle unterliegen den Nutzungsbedingungen von Google.
