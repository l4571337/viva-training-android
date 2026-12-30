# VIVA Training

Native Android-App für den lokalen Dateiaustausch mit dem Skill **viva-training**. Die Oberfläche ist vollständig deutsch und für die Bedienung auf einem Google Pixel 7 (1080 × 2400 px, 420 dpi) ausgelegt. Sie skaliert Schriften und Touchtargets mit den Android-Einstellungen.

## Funktionsumfang

- Import von `viva-plan-JJJJ-MM-TT.json` über den Android-Dialog **OpenDocument**
- strenge Validierung von `viva-training-plan@1` vor jeder Room-Schreiboperation
- ausschließlich Anzeige der Sitzung mit dem heutigen Datum in **Europe/Berlin**
- lokale Sitzungserfassung mit Room: Sätze, Gewicht, Wiederholungen/Sekunden, RIR, Technik, Schmerz und Notizen
- automatischer Übungs- und Pausentimer als Foreground Service, auch bei gesperrtem Bildschirm
- rotations- und prozessfeste Eingaben und Timerzustand
- Abschluss als **Abgeschlossen** oder **Ausgefallen**
- geprüfte Zusammenfassung und manueller Export von `viva-result-JJJJ-MM-TT.json` über **CreateDocument**
- Export von `viva-training-result@1`, einschließlich aller übersprungenen Übungen und aller geplanten Sätze

Es gibt **kein Backend, keine Konten, keine Werbung, kein Analytics, keine INTERNET-Berechtigung und keine Google-Sheets-/Drive-Anbindung**. Android-Backup ist deaktiviert. Eine Ergebnisdatei wird nicht automatisch synchronisiert.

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

Der Release-Build ist minified. Für eine Veröffentlichung sind eine eigene Signaturkonfiguration und eine Prüfung der Play-Richtlinie für `specialUse`-Foreground-Services erforderlich; es ist bewusst keine Signatur oder Veröffentlichung vorkonfiguriert.

## 1. Plan importieren

1. Vom Skill **viva-training** eine UTF-8-JSON-Datei mit Schema `viva-training-plan@1` erhalten.
2. In der App oben rechts das Import-Symbol oder **Trainingsplan importieren** wählen.
3. Die Datei im Systemdialog **OpenDocument** auswählen.
4. Bei Validierungsfehlern erscheint eine deutsche Meldung. Ein defekter Plan wird nicht gespeichert.
5. Bei gleicher `sessionId` **oder** gleichem Datum erscheint eine Warnung. Vorhandene Pläne und alle zugehörigen lokalen Ergebnisse werden nur nach Auswahl von **Endgültig ersetzen** gelöscht und ersetzt.

Die App zeigt danach ausschließlich eine Sitzung, deren inneres Feld `date` dem heutigen Datum in Europe/Berlin entspricht. Der Dateiname allein steuert die Anzeige nicht. Bei keinem Treffer steht dort **Heute kein Training geplant**. Es gibt absichtlich keinen Datums-, Wochen- oder Einheitswähler.

### Beispiele

Unter `examples/` und `app/src/main/assets/fixtures/` liegen:

- `viva-plan-2026-01-12.json`
- `viva-result-2026-01-12.json`

Das Beispiel ist realistisch, hat aber ein festes Datum. Für einen heutigen Test eine Kopie erstellen, das innere `date` auf das heutige Berlin-Datum setzen, eine neue eindeutige `sessionId` vergeben und die Datei passend benennen. Nicht lediglich den Dateinamen ändern. Die Links unter `example.com` sind reservierte Fixture-Adressen und keine echten Übungsanleitungen.

## 2. Training durchführen

1. Heutigen Plan öffnen und **Training starten** wählen. Startzeit und alle geplanten Sätze werden lokal angelegt.
2. Die aktuelle Übung und der aktuelle Satz sind durch Text und Rahmen markiert.
3. **Satz starten** wählen. Bei positiver `workSeconds` startet automatisch der Übungstimer.
4. Pro Satz Gewicht, Wiederholungen **oder** Sekunden und optional RIR erfassen. Danach **Abgeschlossen** oder **Nicht ausgeführt** wählen.
5. Nach einem abgeschlossenen Satz startet bei positiver `restSeconds` automatisch der Pausentimer.
6. Pro Übung Technik, Schmerz (0–10 oder keine Angabe) und Notiz erfassen. Ein hinterlegter http/https-Link öffnet eine externe Anleitung.
7. Der Timer bietet **Start** (über den Satz), **Pause**, **Fortsetzen**, **Überspringen**, **+15 Sekunden** sowie einen Test für **Ton und Vibration**. Dieselben wichtigen Kontrollen sind in der Benachrichtigung verfügbar.

Beim ersten Timer-Hinweis kann Android 13+ nach der Benachrichtigungsberechtigung fragen. Ohne Erlaubnis kann der Vordergrunddienst weiterlaufen, das System kann seine Benachrichtigung aber ausblenden. Ton/Vibration hängen zusätzlich von Geräteeinstellungen und Hardware ab.

Die monotone Zeitbasis ist `SystemClock.elapsedRealtime`. Endzeiten und Pausenstates liegen in Room. Nach Rotation oder Prozessneustart wird der Zustand wiederhergestellt. Jeder Timer-Start erhält eine eigene `TimerIdentity` aus `sessionId`, interner Planrevision und zufälliger `timerId`; die ID wird bereits beim Klick erzeugt und von der FIFO-Warteschlange für sofort folgende Aktionen verwendet. Trainingsänderung und automatischer Timerstart oder Timerabbruch werden in derselben Room-Transaktion gespeichert. Der Service validiert Revision, Sitzungsstatus und Identität ebenfalls transaktional und verwirft veraltete Kommandos. Finish-Signale liegen in einer unabhängigen dauerhaften Outbox; Timer-Ersetzung oder SKIP löscht einen ausstehenden Auftrag nicht, ein Reimport storniert ihn dagegen generationsbezogen. Leere oder Whitespace-Timer-IDs werden beim Restore und vor jeder Signalausgabe verworfen. Ein restaurierter FINISHED-Altstand ohne Outbox-Eintrag wird als bereits bestätigt markiert, damit kein alter Alarm erneut auslöst; ein tatsächlich vorhandener Pending-Auftrag bleibt erhalten. Nach einem vollständigen Geräteneustart dient die zusätzlich gespeicherte Wanduhr-Endzeit als Fallback, weil `elapsedRealtime` dann neu beginnt. Ist die Boot-ID nicht eindeutig lesbar, wird ebenfalls konservativ die Wanduhr verwendet.

## 3. Abschließen und exportieren

1. **Training abschließen** wählen.
2. Status **Abgeschlossen** oder **Ausgefallen**, optionales RPE (0–10) und Sitzungsnotiz erfassen.
3. Die Zusammenfassung prüft Datum, `sessionId`, Start/Ende/Dauer, RPE sowie jede Übung und jeden Satz.
4. **JSON-Datei speichern …** wählen und im Systemdialog **CreateDocument** einen Ort bestätigen. Bei einem bereits nichtleeren Content-URI-Ziel einen **neuen Dateinamen** wählen; vorhandene Ergebnisse werden nicht überschrieben.
5. Die entstandene `viva-result-JJJJ-MM-TT.json` anschließend **manuell** im Chat mit **viva-training** hochladen.

Eine noch laufende Sitzung kann nicht exportiert werden. „Abgeschlossen“ erfordert einen Trainingsstart. „Ausgefallen“ kann ohne Start gespeichert werden; dann sind Start, Ende und Dauer `null`. Wurde bereits trainiert und die Einheit später als ausgefallen markiert, bleiben die tatsächlich erfassten Zeiten erhalten. File-Ziele werden über eine temporäre Datei und atomares Verschieben ersetzt; schlägt das Schreiben fehl, bleibt eine vorhandene Datei unverändert. Content-Ziele werden nur über eine einzige gesperrte Gateway-Operation beschrieben: Metadaten müssen vorhanden sein, der Provider muss `rw` und `tryLock` unterstützen, und die Leerprüfung erfolgt unter dem Lock ohne vorheriges Abschneiden. Fehlt eine dieser Garantien, bricht die App mit einer deutschen Meldung ab, statt ein möglicherweise vorhandenes Ergebnis zu überschreiben.

## Tests

### Lokale Unit-Tests

- `PlanValidatorTest`: Schema, Pflichtfelder, Datum, Indizes, Satz-/Timer-/Wiederholungswerte, doppelte IDs und Fixtures
- `TodayPlanSelectorTest`: exakter Tagesfilter und kein Treffer bei anderen Daten
- `TimerStateTest`: Start, Pause, Fortsetzen, +15 s, Ende, Prozess- und Geräte-Neustart
- `ResultMapperTest`: unveränderte Planwerte, Statusableitung, übersprungene Übungen und Wiederholungs-/Zeitregeln
- `ResultValidatorTest`: RPE-/Schmerz-Grenzen sowie ISO-Zeitstempel und Dauer-Konsistenz

### Instrumentierte Tests

- `ImportInstrumentedTest`: echter `ContentResolver`-Import, Validierung vor Room und Ersetzen-Schutz
- `ExportInstrumentedTest`: Ergebnis-Mapping, UTF-8-Datei-/Content-Ziele sowie Race-, Lese- und Schreibfehlerfälle
- `ContentResolverExportInstrumentedTest`: produktiver `ResultFileWriter` über einen echten Debug-`ContentProvider` und `ContentResolver`, inklusive Leer-Schreibzugriff, Nichtleer-Verweigerung, Metadaten-/Descriptor-Fehlern, Lock-Konkurrenz und Device-Fehlern
- `RestartInstrumentedTest`: Room und Timer nach tatsächlichem Schließen/Neueröffnen der Datenbank
- `MigrationInstrumentedTest`: echte Room-Migrationen 1→5 und 4→5 inklusive Schema-Validierung, Revisions-Backfill, Legacy-FINISHED-Schutz sowie Pending-/bestätigter Signale und Blank-ID-Fällen
- `TimerServiceInstrumentedTest`: realer Foreground Service bis zum persistierten `FINISHED`-Zustand, Schutz vor fremden/veralteten Identitäten und stabile Legacy-Timer-ID
- `TrainingViewModelInstrumentedTest`: Klick-Zeit-Identität bei sofortiger Pause und atomares Finish nach einem queued Timerstart
- `TimerSignalDeliveryInstrumentedTest`: Outbox bei Timer-Ersetzung, generationsbezogener Reimport-Stornierung, Blank-ID-Schutz und Wiederholung nach einem Fehler vor der Bestätigung
- `UiSmokeInstrumentedTest`: realer Compose-Ablauf inklusive Activity-Recreate und fünf Screenshot-Aufnahmen

Die instrumentierten Tests benötigen ein Gerät mit Android 8.0 oder neuer. Sie automatisieren nicht den systemeigenen Dateidialog. Import und Datei-Export verwenden Datei-URIs; die zusätzliche Export-Suite ruft den produktiven Schreiber über einen echten `ContentResolver` und einen nur im Debug-APK registrierten Test-`ContentProvider` auf. Dieser Provider ist nicht exported und fehlt im Release-Manifest. Der Service-Test setzt voraus, dass kein fremder Timer aktiv ist. Der UI-Test wird übersprungen, wenn heute bereits ein Plan vorhanden ist; auf Android 10+ erteilt er die Benachrichtigungsberechtigung auf dem Testgerät und legt Screenshots unter `Download/VivaTraining/<runId>/` ab.

### Verifizierter Abschlussstand

Der vollständige Befehl `./gradlew clean :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :app:connectedDebugAndroidTest` wurde auf dem Pixel-7-Emulator (Android 14) erfolgreich ausgeführt:

- **25 Unit-Tests:** 0 Fehler, 0 übersprungen; zusätzlich mit `--rerun-tasks` vollständig erneut ausgeführt
- **39 instrumentierte Tests:** 0 Fehler, 0 übersprungen
- **Lint:** 0 Fehler, 22 Warnungen; die Hinweise stehen in `app/build/reports/lint-results-debug.html`
- **APKs:** `app/build/outputs/apk/debug/app-debug.apk` und `app/build/outputs/apk/release/app-release-unsigned.apk`

## Projektstruktur

```text
app/src/main/java/de/viva/training/
├── data/
│   ├── dto/          # kotlinx.serialization Plan- und Ergebnis-DTOs
│   ├── file/         # UTF-8 OpenDocument-Leser / CreateDocument-Schreiber
│   ├── local/        # Room-Entities, DAOs und Datenbank
│   ├── PlanJson.kt   # strenges JSON-Parsing
│   ├── PlanValidator.kt
│   ├── TrainingRepository.kt
│   ├── ResultMapper.kt
│   └── ResultValidator.kt
├── timer/            # reiner Zustandsautomat, Mapper, Service, Ton/Vibration
├── ui/               # Compose-Screens und Material-3-Komponenten
├── viewmodel/        # Home-, Training- und Export-ViewModels
└── util/BerlinTime.kt
```

Weitere Annahmen und Fachregeln stehen in [`docs/ANNAHMEN.md`](docs/ANNAHMEN.md).
