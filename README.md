# Komet

Chat-App für Android, die ein Sprachmodell lokal auf dem Gerät ausführt – offline, ohne Konto, ohne Backend. Gebaut für ein Galaxy S24, läuft auf jedem Gerät mit Android 9+, arm64 und mindestens 8 GB RAM.

[![Android](https://github.com/INDDYtran/komet/actions/workflows/android.yml/badge.svg)](https://github.com/INDDYtran/komet/actions/workflows/android.yml)

## Status

- Debug- und Release-Build laufen durch (`./gradlew :app:assembleDebug`, `:app:assembleRelease` inkl. R8), sechs Unit-Tests sind grün.
- **Auf echter Hardware noch nicht verifiziert.** Decode-Tempo, Kamera/Galerie/PDF-Rendering, Vision, Sprach-Ein- und -Ausgabe sowie der Hintergrunddienst sind ungetestet. Die Zahlen liefert die App selbst: Drawer → Diagnose → Selbsttest.
- **Screenshots fehlen**, weil sie nur auf dem Gerät entstehen können. Ein Mockup wäre eine Behauptung über eine Oberfläche, die niemand gesehen hat.

## Was drin ist

- **Drei lokale Modelle**: Turbo (Qwen3 0.6B, 614 MB), Fast (Gemma 4 E2B, 2,6 GB), Stark (Gemma 4 E4B, 3,7 GB). Fast und Stark verstehen Fotos, Turbo nicht.
- **Katalog im Markt**: sechs weitere LiteRT-LM-Bundles (Qwen3.5 0.8B und 0.8B-VL, Qwen2.5 1.5B, LFM 2.5, LFM3 VL, DeepSeek R1 1.5B) mit Größe und SHA-256, ladbar und danach im Modus-Chip. Gesperrte Repos (Gemma 3 270M, Llama 3.2 1B/3B) stehen nur als Hinweis da – die antworten mit HTTP 401.
- **Bild-Input**: Kamera, Galerie (bis zu drei Bilder) und PDF-Seiten, die als Bilder an das Vision-Modell gehen – ohne OCR-Umweg.
- **Sprache**: rein über die On-Device-Erkennung (`EXTRA_PREFER_OFFLINE`), raus über die System-TTS.
- **Chat**: Markdown mit Codeblöcken und Kopierknopf, Streaming, Stop, »Weiter« für abgeschnittene Antworten, Neu generieren, Gedanken ein-/ausklappbar, Live-tok/s.
- **Antworten überleben den Hintergrund**: ein Vordergrunddienst hält den Prozess am Leben, Teilantworten werden alle 1,2 s gesichert und nach einem Absturz als »abgebrochen« markiert statt zu verschwinden.
- **Kontextfenster wird verwaltet**: 4096 Tokens, älteste Turns fallen raus, bevor das Modell überläuft; ein Banner sagt, wie viele Nachrichten draußen bleiben.
- **Teilen-Ziel**: Text und Fotos aus jeder App an Komet schicken, und »Text markieren → Komet« in jedem Eingabefeld.
- **Connection-Markt**: zusätzlich zu den lokalen Modellen beliebige OpenAI-kompatible Endpoints (xAI, OpenRouter, Ollama, LM Studio) inkl. Test-Button.
- **Modell-Download** als Vordergrunddienst, fortsetzbar, mit Größen- und SHA-256-Prüfung plus »Prüfen«-Knopf für installierte Dateien.
- **Daten in der Hand**: Chat als Markdown exportieren, alle Chats als JSON exportieren und wieder importieren, Löschen mit »Rückgängig«.
- **App-Sperre** über Fingerabdruck oder Gerätesperre beim Start.
- **Diagnose**: Geräte-Report, Thermalstatus, Selbsttest (TTFT, tok/s), Ringpuffer-Log zum Teilen.

## Bauen

Voraussetzungen: JDK 17 und Android SDK 35 (Platform + Build-Tools). Gradle muss **nicht** installiert werden – der mitgelieferte Wrapper lädt Gradle 8.11.1 beim ersten Aufruf selbst herunter (ca. 130 MB, landet in `~/.gradle/wrapper/dists`).

```bash
export JAVA_HOME=/pfad/zu/jdk17
export ANDROID_HOME=/pfad/zu/android-sdk
./gradlew :app:assembleDebug
```

Unter Windows: `gradlew.bat :app:assembleDebug`.

`local.properties` mit `sdk.dir=…` anlegen (nicht eingecheckt) – oder `ANDROID_HOME` gesetzt lassen. Das Projekt baut pro ABI eine eigene APK:

| Datei | Größe | Zweck |
| --- | --- | --- |
| `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk` | ~42 MB | Sideload aufs Telefon |
| `app/build/outputs/apk/debug/app-x86_64-debug.apk` | ~43 MB | Emulator |
| `app/build/outputs/apk/debug/app-universal-debug.apk` | ~53 MB | egal wo, eine Datei |

Ein Release-Build mit R8 (`./gradlew :app:assembleRelease`) landet bei ~14 MB für arm64; ohne `keystore.properties` ist er unsigniert.

Mitgeliefert: `gradlew`, `gradlew.bat` und `gradle/wrapper/` (Jar + `gradle-wrapper.properties` mit Distributions-URL und SHA-256-Summe). Wenn du die Gradle-Version anhebst, danach `./gradlew wrapper --gradle-version <version>` aufrufen, damit Skripte und Jar dazu passen.

## Signieren

```bash
keytool -genkeypair -v -keystore komet-release.jks -alias komet \
  -keyalg RSA -keysize 4096 -validity 10000
cp keystore.properties.example keystore.properties   # Werte eintragen
```

`keystore.properties` und `*.jks` sind gitignored. In CI kommen dieselben vier Werte als Secrets, dann signiert der Build automatisch; ohne sie baut er unsigniert weiter.

## Modelle

Die `.litertlm`-Bundles werden beim ersten Start in der App geladen und gegen die in `ModelCatalog.kt` hinterlegte SHA-256 geprüft. Nichts davon liegt im Repo.

| Modus | Modell | Datei | SHA-256 (Anfang) |
| --- | --- | --- | --- |
| Turbo | Qwen3 0.6B | 613.722.264 B | `c5f39b41…` |
| Fast | Gemma 4 E2B | 2.588.147.712 B | `18193810…` |
| Stark | Gemma 4 E4B | 3.659.530.240 B | `0b2a8980…` |

Alle drei Repositories sind öffentlich; die Gemma-3-Bundles von `litert-community` sind es **nicht** (Hugging-Face-Login nötig) und taugen deshalb nicht als Default.

## Datenschutz

Alles bleibt auf dem Gerät: keine Analytics, kein Crash-Reporting, kein Konto. API-Keys für Remote-Endpoints liegen AES-GCM-verschlüsselt hinter einem Keystore-Schlüssel. Chat-Datenbank und Anhänge sind dagegen unverschlüsselt im App-Speicher – dafür gibt es die App-Sperre. `allowBackup=false`: ein Gerätewechsel braucht den Export.

## Lizenz

Code steht unter der MIT-Lizenz, siehe [`LICENSE`](LICENSE). Die Gemma-Modelle unterliegen den Nutzungsbedingungen von Google, Qwen3 steht unter Apache 2.0.

English summary: [`README.en.md`](README.en.md) · Installation: [`INSTALL.md`](INSTALL.md)
