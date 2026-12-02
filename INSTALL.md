# Komet installieren

## Voraussetzungen

- Android 9 oder neuer (minSdk 28), arm64-v8a (Galaxy S24) oder x86_64 (Emulator).
- Platz: **Fast** braucht 2,6 GB, **Stark** 3,7 GB. Der Downloader verlangt zusätzlich 250 MB Luft, unter 4 GB frei wird es eng.
- `adb` (Android platform-tools) auf dem Rechner und ein USB-Kabel.

## APK per adb installieren

1. Am Gerät: Einstellungen → Telefoninfo → Softwareinformationen → 7× auf **Buildnummer** tippen.
2. Entwickleroptionen → **USB-Debugging** einschalten, Gerät anstecken, „USB-Debugging zulassen?" bestätigen.
3. Prüfen, dass das Gerät da ist – `device`, nicht `unauthorized`:

   ```bash
   adb devices
   ```

4. Installieren:

   ```bash
   adb install -r Komet-debug.apk
   ```

   `-r` behält vorhandene Daten. Meldet adb `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, ist eine anders signierte Version installiert: `adb uninstall de.komet.chat` und nochmal installieren.

Ohne Kabel geht auch: APK aufs Gerät kopieren, antippen, „Unbekannte Quellen" für den Dateimanager erlauben. Play Protect warnt bei selbst signierten APKs – das ist bei einer Debug-Signatur normal.

## Erster Start: Modell laden

Die APK enthält kein Modell, nur den Downloader. Nach dem Start ist der Chat leer und der Modus-Chip oben rechts („Fast"/„Stark") ausgegraut, solange nichts installiert ist.

1. Drawer öffnen (☰ oben links) → **Connection-Markt**.
2. Bei **Fast** (Gemma 4 E2B, 2,6 GB) oder **Stark** (Gemma 4 E4B, 3,7 GB) auf **Laden** tippen.
3. Der Download läuft als Vordergrunddienst weiter, auch wenn das Display ausgeht; Fortschritt steht in der Benachrichtigung „Modell-Downloads".
4. Nach dem Transfer prüft die App die SHA-256-Summe – erst danach gilt das Modell als installiert und der Modus ist wählbar.

Abbruch ist harmlos: Die angefangene Datei bleibt als `.part` liegen, der nächste Start setzt per HTTP-Range an derselben Stelle fort. Gespeichert wird unter `/data/data/de.komet.chat/files/models/` (`gemma-4-E2B-it.litertlm`, `gemma-4-E4B-it.litertlm`). Platz zurückholen: im Markt bei der Modellkarte auf **Löschen**.

## Diagnose-Ansicht

Drawer (☰) → ganz unten **Diagnose**. Dort steht:

- **Geräte-Report**: App-Version, Gerät, Android-Stand, ABIs, freier RAM.
- **Modelle auf dem Gerät**: welche Datei mit welcher Größe tatsächlich liegt.
- **Selbsttest starten**: fester Prompt auf frischem Chat, liefert Time-to-first-token und tok/s (über die Streaming-Chunks geschätzt).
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
adb logcat -d | grep -iE "litert|gemma|gpu|delegate|out of memory"
```

Was du dort häufig siehst:

| Meldung | Bedeutung |
| --- | --- |
| `Zu wenig Speicher: … MB frei` (im App-Log) | Platz schaffen oder Fast statt Stark nehmen |
| `HTTP 4xx beim Download` | Netz weg oder Hugging-Face blockiert; neu starten setzt fort |
| Download bleibt bei derselben Prozentzahl stehen | Teil-Datei ist kaputt: im Markt **Löschen**, dann neu laden |
| `Kontext: 3900 / 4096 Tokens` | Kontext fast voll → **Kontext leeren**, Verlauf bleibt sichtbar |
| `AndroidRuntime` + Stacktrace | echter Absturz; Auszug aus dem Crash-Puffer mitschicken |
| App wird vom System beendet, während Stark lädt | zu wenig RAM – `adb shell dumpsys meminfo de.komet.chat` zeigt den Verbrauch |

Wenn gar nichts geht: `adb uninstall de.komet.chat`, APK neu installieren, Modell erneut laden. Der Fehlertext aus Diagnose plus die Logcat-Zeilen sind das, womit sich das reproduzieren lässt.
