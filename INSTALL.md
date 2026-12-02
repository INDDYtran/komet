# Komet installieren

## Voraussetzungen

- Android 9 oder neuer (minSdk 28), arm64-v8a (Galaxy S24) oder x86_64 (Emulator).
- Platz: **Turbo** 614 MB, **Fast** 2,6 GB, **Stark** 3,7 GB. Der Downloader verlangt zusätzlich 250 MB Luft, unter 4 GB frei wird es eng.
- `adb` (Android platform-tools) auf dem Rechner und ein USB-Kabel.

## APK per adb installieren

Nimm die Datei für deine CPU: `app-arm64-v8a-debug.apk` fürs Telefon, `app-x86_64-debug.apk` für den Emulator. `app-universal-debug.apk` läuft überall, ist aber ~11 MB größer.

1. Am Gerät: Einstellungen → Telefoninfo → Softwareinformationen → 7× auf **Buildnummer** tippen.
2. Entwickleroptionen → **USB-Debugging** einschalten, Gerät anstecken, „USB-Debugging zulassen?" bestätigen.
3. Prüfen, dass das Gerät da ist – `device`, nicht `unauthorized`:

   ```bash
   adb devices
   ```

4. Installieren:

   ```bash
   adb install -r app-arm64-v8a-debug.apk
   ```

   `-r` behält vorhandene Daten. Meldet adb `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, ist eine anders signierte Version installiert: `adb uninstall de.komet.chat` und nochmal installieren.

Ohne Kabel geht auch: APK aufs Gerät kopieren, antippen, „Unbekannte Quellen" für den Dateimanager erlauben. Play Protect warnt bei selbst signierten APKs – das ist bei einer Debug-Signatur normal.

## Erster Start: Modell laden

Die APK enthält kein Modell, nur den Downloader. Nach dem Start ist der Chat leer und der Modus-Chip oben rechts („Turbo"/„Fast"/„Stark") ausgegraut, solange nichts installiert ist.

1. Drawer öffnen (☰ oben links) → **Connection-Markt**.
2. Bei **Turbo** (614 MB), **Fast** (2,6 GB) oder **Stark** (3,7 GB) auf **Laden** tippen.
3. Der Download läuft als Vordergrunddienst weiter, auch wenn das Display ausgeht; Fortschritt steht in der Benachrichtigung „Modell-Downloads".
4. Nach dem Transfer prüft die App die SHA-256-Summe – erst danach gilt das Modell als installiert.

Abbruch ist harmlos: Die angefangene Datei bleibt als `.part` liegen, der nächste Start setzt per HTTP-Range fort. Gespeichert wird unter `/data/data/de.komet.chat/files/models/`. Platz zurückholen: im Markt bei der Modellkarte auf **Löschen**. Mit **Prüfen** wird eine installierte Datei neu gehasht (dauert bei 3,7 GB ein paar Minuten).

## Was die App darf

Beim ersten Start fragt Komet nach **Benachrichtigungen** (Fortschritt und Antworten im Hintergrund) und beim ersten Mikrofon-Tipp nach **Mikrofon** (Spracheingabe). Kamera und Dateien laufen über den System-Picker, dafür gibt es keine Dauergenehmigung.

## Bilder, PDFs und Sprache

- **＋** im Eingabefeld → Kamera, Galerie (bis zu drei Bilder) oder PDF. Aus einem PDF werden die ersten drei Seiten als Bilder gerendert und mitgeschickt.
- Turbo versteht keine Bilder – dort bleibt der Anhang wirkungslos, das Modell antwortet nur auf den Text.
- **🎙** startet die Spracheingabe (On-Device-Erkennung, offline bevorzugt). Das Mikrofon-Symbol reagiert erst nach erteilter Berechtigung.
- Antwort vorlesen: lange auf die Antwort drücken → **Vorlesen**.
- Text aus einer anderen App schicken: Teilen-Menü → Komet, oder Text markieren → **Komet**.

## Diagnose-Ansicht

Drawer (☰) → ganz unten **Diagnose**. Dort steht:

- **Gerät**: App-Version, Modell, Android-Stand, ABIs, freier RAM, **Thermalstatus**.
- **Modelle auf dem Gerät**: welche Datei mit welcher Größe liegt, **Prüfen** für die SHA-256.
- **Selbsttest starten**: fester Prompt auf frischem Chat, liefert Time-to-first-token und tok/s.
- **Log teilen** / **Kontext leeren**.
- **Log**: Ringpuffer mit 400 Zeilen, neueste oben, Fehler rot.

## Wenn etwas klemmt

Die App schreibt ihr Log **nicht** in Logcat – es lebt nur im Speicher und im Diagnose-Export. Für Probleme also zuerst: Diagnose → **Log teilen**.

Zusätzlich schreibt der Crash-Handler Dateien nach `files/logs/`. Beim Debug-Build kommst du ohne Root heran:

```bash
adb shell run-as de.komet.chat ls files/logs
adb shell run-as de.komet.chat cat files/logs/crash-XXXX.txt > crash.txt
```

System-Logcat brauchst du für alles, was vor dem eigenen Log passiert (native LiteRT-Schicht, GPU, echter Absturz). Nur der App-Prozess:

```bash
adb logcat --pid=$(adb shell pidof -s de.komet.chat)
```

Ist die App schon weg, der Crash-Puffer:

```bash
adb logcat -b crash -d | tail -80
```

Natives LiteRT, wenn ein Modell nicht lädt oder die GPU zickt:

```bash
adb logcat -d | grep -iE "litert|gemma|qwen|gpu|delegate|out of memory"
```

Was du dort häufig siehst:

| Meldung | Bedeutung |
| --- | --- |
| `Zu wenig Speicher: … MB frei` (im App-Log) | Platz schaffen oder Turbo statt Stark nehmen |
| `HTTP 4xx beim Download` | Netz weg oder Server blockiert; neu starten setzt fort |
| `HTTP 401` beim Download | Modell-Repository ist nicht öffentlich – das betrifft die Gemma-3-Bundles, nicht die drei eingebauten |
| Download bleibt bei derselben Prozentzahl stehen | Teil-Datei ist kaputt: im Markt **Löschen**, dann neu laden |
| `Prüfsumme stimmt nicht` | Datei beschädigt – löschen und neu laden |
| `abgebrochen – »Weiter« setzt an dieser Stelle fort` | Der Prozess wurde während der Antwort beendet; die Teilantwort ist gesichert |
| Thermalstatus „mäßig/stark" im Diagnose-Report | Das Gerät drosselt; Fast oder Turbo ist dann schneller als Stark |
| `Kontext: 3900 / 4096 Tokens` | Kontext fast voll → **Kontext leeren**, Verlauf bleibt sichtbar |
| `AndroidRuntime` + Stacktrace | echter Absturz; Auszug aus dem Crash-Puffer mitschicken |

Wenn gar nichts geht: `adb uninstall de.komet.chat`, APK neu installieren, Modell erneut laden. Der Fehlertext aus Diagnose plus die Logcat-Zeilen sind das, womit sich das reproduzieren lässt.
