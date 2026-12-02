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

Voraussetzungen: JDK 17, Android SDK 35, Gradle 8.11.1 (AGP 8.7.3). Ein Gradle-Wrapper liegt nicht im Repo.

```bash
export JAVA_HOME=/pfad/zu/jdk17
export ANDROID_HOME=/pfad/zu/android-sdk
gradle :app:assembleDebug
```

`local.properties` mit `sdk.dir=…` anlegen (nicht eingecheckt). Die Debug-APK landet unter `app/build/outputs/apk/debug/app-debug.apk`.

## Modell-Dateien

Die `.litertlm`-Bundles werden beim ersten Start in der App geladen (2,6 GB bzw. 3,7 GB) und gegen die in `ModelCatalog.kt` hinterlegte SHA-256 geprüft. Nichts davon liegt im Repo.

## Datenschutz

Alles bleibt auf dem Gerät: keine Analytics, kein Crash-Reporting, kein Konto. API-Keys für Remote-Endpoints liegen AES-GCM-verschlüsselt hinter einem Keystore-Schlüssel.

## Lizenz

Noch keine gesetzt – bitte vor einer Veröffentlichung klären.
