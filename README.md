
Native Android-App für den lokalen JSON-Texttausch mit dem Skill **viva-training**. Die Oberfläche ist vollständig deutsch und für die Bedienung auf einem Google Pixel 7 (1080 × 2400 px, 420 dpi) ausgelegt. Sie skaliert Schriften und Touchtargets mit den Android-Einstellungen.

## Funktionsumfang

- Import von `viva-training-plan@1` als JSON-Text direkt aus der Zwischenablage oder aus einem Textfeld
- Export von `viva-training-result@1` durch **JSON in Zwischenablage kopieren**
- keine Datei-Dialoge in der aktuellen Bedienung: weder **OpenDocument** noch **CreateDocument**
- strenge Validierung vor jeder Room-Schreiboperation
- ausschließlich Anzeige der Sitzung mit dem heutigen Datum in **Europe/Berlin**
- lokale Sitzungserfassung mit Room: Sätze, Gewicht, Wiederholungen/Sekunden, RIR, Technik, Schmerz und Notizen
- automatischer Übungs- und Pausentimer als Foreground Service, auch bei gesperrtem Bildschirm
- Bildschirm bleibt nur während einer geöffneten, aktiven Trainingseinheit im Vordergrund wach
- rotations- und prozessfeste Trainingseingaben und Timerzustand; Importentwürfe überleben Rotation, müssen nach einem Prozessneustart aber erneut eingefügt werden
- Abschluss als **Abgeschlossen** oder **Ausgefallen**
- geprüfte Zusammenfassung vor dem Kopieren, einschließlich aller übersprungenen Übungen und aller geplanten Sätze

Es gibt **kein Backend, keine Konten, keine Werbung, kein Analytics, keine INTERNET-Berechtigung und keine Google-Sheets-/Drive-Anbindung**. Android-Backup ist deaktiviert. Ein Ergebnis-JSON wird nicht automatisch synchronisiert.

## SDK- und Build-Voraussetzungen

| Einstellung | Wert | Bedeutung |
|---|---:|---|
| `minSdk` | **26** | Android 8.0; `java.time` ist ab dieser API nativ verfügbar |
| `targetSdk` | **35** | Android 15; aktuelle Benachrichtigungs- und Foreground-Service-Regeln |
| `compileSdk` | **35** | Build gegen Android 15 |
| JVM | **17** | von AGP und Kotlin konfiguriert |
| Android Gradle Plugin | **8.9.1** | Gradle Kotlin DSL |
| Gradle Wrapper | **8.11.1** | mitgeliefert über `gradlew` |
| Kotlin | **2.1.20** | inklusive Compose- und Serialization-Plugin |

In Android Studio ein aktuelles JDK 17 und Android SDK 35 installieren. Das Projekt enthält den Gradle Wrapper; ein global installiertes Gradle ist nicht nötig.

```bash
# Unit-Tests und Debug-APK
./gradlew :app:testDebugUnitTest :app:assembleDebug

# APK installieren, wenn genau ein Gerät verbunden ist
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Instrumentierte Tests auf einem laufenden Emulator/Gerät
./gradlew :app:connectedDebugAndroidTest

# Release-APK (vor einer Veröffentlichung eigene Signaturkonfiguration ergänzen)
./gradlew :app:assembleRelease
```

Falls Gradle das Android-SDK nicht findet, setze `ANDROID_HOME` und `ANDROID_SDK_ROOT` auf das SDK-Verzeichnis oder lege eine lokale `local.properties` an. Letztere darf nicht committed werden.

Der Release-Build ist minified. Für eine Veröffentlichung sind eine eigene Signaturkonfiguration und eine Prüfung der Play-Richtlinie für `specialUse`-Foreground-Services erforderlich; es ist bewusst keine produktive Signatur oder Veröffentlichung vorkonfiguriert. Die separat erzeugte Test-APK verwendet den lokalen Android-Debug-Schlüssel und ist keine Produktivsignatur.

## 1. Plan importieren

1. Vom Skill **viva-training** den vollständigen JSON-Text mit Schema `viva-training-plan@1` kopieren.
2. In der App oben rechts das Einfüge-Symbol oder **Trainingsplan als Text importieren** wählen.
3. **Aus Zwischenablage importieren** wählen. Alternativ den JSON-Text in das Textfeld einfügen und **Text importieren** wählen.
4. Bei Validierungsfehlern erscheint eine deutsche Meldung. Ein defekter oder leerer Text wird nicht gespeichert. Der Import ist auf 2 MiB UTF-8-Text begrenzt.
5. Der Textentwurf liegt nur im ViewModel und nicht im Android-Saved-State. Er übersteht eine Rotation; nach einem Prozessneustart ist er bewusst leer und muss erneut eingefügt werden. So kann auch ein fast 2 MiB großer Entwurf keine Binder-Transaktion sprengen.
6. Bei gleicher `sessionId` **oder** gleichem Datum erscheint eine Warnung. Vorhandene Pläne und alle zugehörigen lokalen Ergebnisse werden nur nach Auswahl von **Endgültig ersetzen** gelöscht und ersetzt.

Die App zeigt danach ausschließlich eine Sitzung, deren inneres Feld `date` dem heutigen Datum in Europe/Berlin entspricht. Ein Dateiname steuert die Anzeige nicht. Bei keinem Treffer steht dort **Heute kein Training geplant**. Es gibt absichtlich keinen Datums-, Wochen- oder Einheitswähler.

### Beispiele

Unter `examples/` und `app/src/main/assets/fixtures/` liegen:

- `viva-plan-2026-01-12.json`
- `viva-result-2026-01-12.json`

Das Beispiel ist realistisch, hat aber ein festes Datum. Für einen heutigen Test den Inhalt kopieren, das innere `date` auf das heutige Berlin-Datum setzen und eine neue eindeutige `sessionId` vergeben. Die Dateinamen dienen nur der Ablage der Beispiele. Die Links unter `example.com` sind reservierte Fixture-Adressen und keine echten Übungsanleitungen.

## 2. Training durchführen

1. Heutigen Plan öffnen und **Training starten** wählen. Startzeit und alle geplanten Sätze werden lokal angelegt.
2. Die aktuelle Übung und der aktuelle Satz sind durch Text und Rahmen markiert.
3. **Satz starten** wählen. Bei positiver `workSeconds` startet automatisch der Übungstimer.
4. Pro Satz Gewicht, Wiederholungen **oder** Sekunden und optional RIR erfassen. Danach **Abgeschlossen** oder **Nicht ausgeführt** wählen.
5. Nach einem abgeschlossenen Satz startet bei positiver `restSeconds` automatisch der Pausentimer.
6. Pro Übung Technik, Schmerz (0–10 oder keine Angabe) und Notiz erfassen. Ein hinterlegter http/https-Link öffnet eine externe Anleitung.
7. Der Timer bietet **Start** (über den Satz), **Pause**, **Fortsetzen**, **Überspringen**, **+15 Sekunden** sowie einen Test für **Ton und Vibration**. Dieselben wichtigen Kontrollen sind in der Benachrichtigung verfügbar.
8. Beim Start eines Übungs- oder Pausentimers öffnet sich ein Pop-up in der App mit Countdown und denselben Steuerungen. Das **X** schließt nur das Pop-up; der Timer läuft im Hintergrund weiter. Über das **Timer-Symbol in der oberen App-Leiste** lässt sich das Pop-up wieder öffnen.

Beim ersten Timer-Hinweis kann Android 13+ nach der Benachrichtigungsberechtigung fragen. Ohne Erlaubnis kann der Vordergrunddienst weiterlaufen, das System kann seine Benachrichtigung aber ausblenden. Ton/Vibration hängen zusätzlich von Geräteeinstellungen und Hardware ab.

**Bildschirmwachhaltung:** Solange eine gestartete, nicht abgeschlossene Einheit in der Trainingsansicht geöffnet und die Activity im Vordergrund (`RESUMED`) ist, verhindert `FLAG_KEEP_SCREEN_ON` das automatische Ausschalten. Beim Verlassen der Ansicht, bei Hintergrundwechsel oder nach Abschluss wird das Flag entfernt. Es wird kein Wake Lock und keine zusätzliche Berechtigung verwendet. Der Timer selbst läuft unabhängig davon als Foreground Service weiter.

Die monotone Zeitbasis ist `SystemClock.elapsedRealtime`. Endzeiten und Pausenstates liegen in Room. Nach Rotation oder Prozessneustart wird der Zustand wiederhergestellt. Jeder Timer-Start erhält eine eigene `TimerIdentity` aus `sessionId`, interner Planrevision und zufälliger `timerId`; die ID wird bereits beim Klick erzeugt und von der FIFO-Warteschlange für sofort folgende Aktionen verwendet. Trainingsänderung und automatischer Timerstart oder Timerabbruch werden in derselben Room-Transaktion gespeichert. Der Service validiert Revision, Sitzungsstatus und Identität ebenfalls transaktional und verwirft veraltete Kommandos. Finish-Signale liegen in einer unabhängigen dauerhaften Outbox; Timer-Ersetzung oder SKIP löscht einen ausstehenden Auftrag nicht, ein Reimport storniert ihn dagegen generationsbezogen. Leere oder Whitespace-Timer-IDs werden beim Restore und vor jeder Signalausgabe verworfen. Ein restaurierter FINISHED-Altstand ohne Outbox-Eintrag wird als bereits bestätigt markiert, damit kein alter Alarm erneut auslöst; ein tatsächlich vorhandener Pending-Auftrag bleibt erhalten. Nach einem vollständigen Geräteneustart dient die zusätzlich gespeicherte Wanduhr-Endzeit als Fallback, weil `elapsedRealtime` dann neu beginnt. Ist die Boot-ID nicht eindeutig lesbar, wird ebenfalls konservativ die Wanduhr verwendet.

## 3. Abschließen und als Text kopieren

1. **Training abschließen** wählen.
2. Status **Abgeschlossen** oder **Ausgefallen**, optionales RPE (0–10) und Sitzungsnotiz erfassen.
3. Die Zusammenfassung prüft Datum, `sessionId`, Start/Ende/Dauer, RPE sowie jede Übung und jeden Satz.
4. **JSON in Zwischenablage kopieren** wählen. Vor dem Kopieren prüft die App erneut, ob der angezeigte Trainingsstand noch aktuell ist.
5. Den kopierten Text anschließend **manuell** im Chat mit **viva-training** einfügen. Der empfohlene Dateiname `viva-result-JJJJ-MM-TT.json` wird nur angezeigt, falls du den Text extern als Datei ablegen möchtest.

Die erneute Ergebnisprüfung und das eigentliche Clipboard-Schreiben laufen in derselben Repository-Sperre auf dem Main-Thread. Ein bestätigter Reimport kann daher nicht zwischen Prüfung und Kopieren dazwischenkommen. Das Android-Gateway verlangt eine fortgesetzte, fokussierte Activity und liest den geschriebenen Literaltext zur Bestätigung zurück; ohne Fokus oder Readback erscheint ein deutscher Wiederholungsfehler statt einer Erfolgsmeldung. Beim Lesen werden ausschließlich `ClipData.Item.text` berücksichtigt – URI- und Intent-Clips werden nicht über einen ContentProvider aufgelöst.

Eine noch laufende Sitzung kann nicht exportiert werden. „Abgeschlossen“ erfordert einen Trainingsstart. „Ausgefallen“ kann ohne Start gespeichert werden; dann sind Start, Ende und Dauer `null`. Wurde bereits trainiert und die Einheit später als ausgefallen markiert, bleiben die tatsächlich erfassten Zeiten erhalten.

Die aktuelle Oberfläche schreibt keine Ergebnisdatei und öffnet keinen Dateidialog. Die Zwischenablage ist systemweit verfügbar; sensible Trainingsdaten deshalb nur kopieren, wenn du das möchtest. Es gibt keine automatische Synchronisation und keine Cloud-Anbindung.

> **Hinweis zur früheren Dateivariante:** `PlanFileReader`, `ResultFileWriter` und ihre Tests auf niedriger Ebene sind aus der vorherigen Version erhalten. Die aktuelle Oberfläche ruft sie nicht mehr auf und besitzt keine `OpenDocument`- oder `CreateDocument`-Launcher mehr.

## Tests

### Lokale Unit-Tests

- `PlanValidatorTest`: Schema, Pflichtfelder, Datum, Indizes, Satz-/Timer-/Wiederholungswerte, doppelte IDs und Fixtures
- `TodayPlanSelectorTest`: exakter Tagesfilter und kein Treffer bei anderen Daten
- `TimerStateTest`: Start, Pause, Fortsetzen, +15 s, Ende, Prozess- und Geräte-Neustart
- `ResultMapperTest`: unveränderte Planwerte, Statusableitung, übersprungene Übungen und Wiederholungs-/Zeitregeln
- `ResultValidatorTest`: RPE-/Schmerz-Grenzen sowie ISO-Zeitstempel und Dauer-Konsistenz

### Instrumentierte Tests

- `ClipboardGatewayInstrumentedTest`: echter Android-Clipboard-Roundtrip mit UTF-8-JSON und Label, Readback, Fokusablehnung sowie URI-/Intent-Clips ohne Provider-I/O
- `ClipboardViewModelInstrumentedTest`: JSON-Textimport ohne Datei, Validierungsfehler, erneute Exportprüfung, Schreibfehler sowie die Sperre gegen einen Reimport zwischen Prüfung und Schreiben
- `ImportDraftRotationInstrumentedTest`: großer Entwurf im ViewModelStore über Rotation und bewusst leerer Entwurf in einem neuen Store nach Prozessneustart
- `ImportDraftUiRotationInstrumentedTest`: kleiner Entwurf über eine echte Activity-Recreation einschließlich Compose-Dialog
- `ImportInstrumentedTest`: Validierung vor Room und Ersetzen-Schutz; zusätzlich Bestandstest des früheren Datei-Lesers
- `ExportInstrumentedTest` und `ContentResolverExportInstrumentedTest`: Bestandstests der nicht mehr von der UI aufgerufenen Datei-Helfer
- `RestartInstrumentedTest`: Room und Timer nach tatsächlichem Schließen/Neueröffnen der Datenbank
- `MigrationInstrumentedTest`: echte Room-Migrationen 1→5 und 4→5 inklusive Schema-Validierung, Revisions-Backfill, Legacy-FINISHED-Schutz sowie Pending-/bestätigter Signale und Blank-ID-Fällen
- `TimerServiceInstrumentedTest`: realer Foreground Service bis zum persistierten `FINISHED`-Zustand, Schutz vor fremden/veralteten Identitäten und stabile Legacy-Timer-ID
- `TrainingViewModelInstrumentedTest`: Klick-Zeit-Identität bei sofortiger Pause und atomares Finish nach einem queued Timerstart
- `TimerSignalDeliveryInstrumentedTest`: Outbox bei Timer-Ersetzung, generationsbezogener Reimport-Stornierung, Blank-ID-Schutz und Wiederholung nach einem Fehler vor der Bestätigung
- `UiSmokeInstrumentedTest`: realer Compose-Ablauf mit Clipboard-Import und -Export, Timer-Pop-up einschließlich X-/Wiederöffnen-Prüfung, Activity-Recreate, Lebenszyklus- und Navigationsprüfung des Bildschirmflags sowie sieben Screenshot-Aufnahmen

Die instrumentierten Tests benötigen ein Gerät mit Android 8.0 oder neuer. Der Clipboard-Systemtest benötigt eine fokussierte Activity, weil Android Lesezugriffe im Hintergrund einschränkt. Der Service-Test setzt voraus, dass kein fremder Timer aktiv ist. Der UI-Test wird übersprungen, wenn heute bereits ein Plan vorhanden ist; auf Android 10+ erteilt er die Benachrichtigungsberechtigung auf dem Testgerät und legt Screenshots unter `Download/VivaTraining/<runId>/` ab.

### Verifizierter Abschlussstand

Der vollständige Befehl `./gradlew clean :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:connectedDebugAndroidTest` wurde erfolgreich abgeschlossen: **BUILD SUCCESSFUL in 2m 44s**, 135 Tasks (68 ausgeführt, 63 aus dem Cache, 4 up-to-date).

- **25 Unit-Tests:** 0 Fehler, 0 Errors, 0 übersprungen. Zusätzlich mit `--rerun-tasks` tatsächlich ausgeführt: 30 Tasks, **BUILD SUCCESSFUL in 1m 2s**.
- **47 instrumentierte Tests:** 0 Fehler, 0 Errors, 0 übersprungen auf dem Pixel-7-AVD `VivaTest` mit Android 14.
- **Lint:** 0 Fehler, 22 Warnungen (überwiegend Hinweise zu Gradle-Abhängigkeiten).
- **APKs:** `app/build/outputs/apk/debug/app-debug.apk` und `app/build/outputs/apk/release/app-release-unsigned.apk`.

### Signierte Test-APK

Die aktuelle Release-Ausgabe wurde zipalignt und lokal test-signiert:

- Datei: `app/build/outputs/apk/release/viva-training-test-signed.apk`
- SHA-256: `2d6a195dc2f8503f1d8a72287ca3f9239349c3d20fd05cfa89e885167a1079c1`
- `apksigner verify`: **v2 und v3 erfolgreich**, ein Signer (`CN=Android Debug`)
- Installation mit `adb install -r` auf dem Android-14-Emulator: **Success**
- anschließender Release-Kaltstart von `de.viva.training/.MainActivity`: erfolgreich, kein App-Crash

**Wichtig:** Diese APK ist ausschließlich für Tests und direkte Installation gedacht. Der Debug-Schlüssel ist nicht für Play Store oder produktive Verteilung geeignet. Für eine echte Verteilung muss dieselbe Anwendung mit einem sicher verwahrten eigenen Release-Schlüssel signiert werden. Die APK und der Keystore sind nicht im Git-Repository enthalten.

## Projektstruktur

```text
app/src/main/java/de/viva/training/
├── data/
│   ├── dto/          # kotlinx.serialization Plan- und Ergebnis-DTOs
│   ├── file/         # Bestand: frühere Datei-Helfer, von der UI nicht aufgerufen
│   ├── local/        # Room-Entities, DAOs und Datenbank
│   ├── PlanJson.kt   # strenges JSON-Parsing
│   ├── PlanValidator.kt
│   ├── TrainingRepository.kt
│   ├── ResultMapper.kt
│   └── ResultValidator.kt
├── timer/            # reiner Zustandsautomat, Mapper, Service, Ton/Vibration
├── ui/               # Compose-Screens und Material-3-Komponenten
│   └── components/   # u. a. KeepScreenOn und Importdialog
├── viewmodel/        # Home-, Training- und Export-ViewModels
└── util/             # BerlinTime und ClipboardGateway
```

Weitere Annahmen und Fachregeln stehen in [`docs/ANNAHMEN.md`](docs/ANNAHMEN.md).
