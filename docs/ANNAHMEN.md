# Getroffene Annahmen und Fachregeln

## JSON und Validierung

- Alle in den Schemas genannten Felder müssen in der Importdatei vorhanden sein. Optionale Texte/Zahlen dürfen den Wert `null` haben; ein fehlender Schlüssel ist nicht dasselbe wie `null`.
- `unit` und `location` werden als Text bzw. nullable Text gespeichert, `programWeek` als positive Ganzzahl oder `null`. `sessionId`, `date` und Übungs-`name` dürfen nicht leer sein.
- Das Datum wird strikt als `uuuu-MM-dd` gelesen. Dadurch werden auch unmögliche Daten wie der 30. Februar abgelehnt.
- Die Übungen müssen in der Datei bereits in aufsteigender, lückenloser Reihenfolge ab Index 0 stehen. Die App vergibt keine Indizes neu und verändert `sessionId` nicht.
- `workSeconds == null` definiert eine Wiederholungsübung; ein positiver Wert definiert eine Zeitübung. Die jeweils anderen Felder müssen den vorgegebenen `null`-Regeln entsprechen.
- Geplante Gewichte sind endlich und nichtnegativ. `restSeconds` ist positiv oder `null`. Anleitungslinks werden auf absolute http/https-Adressen beschränkt.
- Aus technischen Schutzgründen akzeptiert der Dateileser maximal 2 MiB pro Importdatei.
- `sessionId` ist global eindeutig. Zusätzlich wird höchstens ein Plan pro Datum gespeichert, damit die Vorgabe „die heutige Sitzung“ eindeutig bleibt. Konflikte über ID **oder Datum** erfordern die ausdrückliche Ersetzen-Bestätigung. Room löscht dabei über Foreign Keys die alten Sitzungen und Eingaben kaskadierend.
- Jede Importgeneration erhält eine interne Planrevision. Die Ersetzen-Bestätigung ist an ID, Datum und Revision des gewarnten Konflikts gebunden; auch direkte Repository-Aufrufe benötigen bei einem Konflikt diesen Stempel. Verspätete Schreib- oder Timeraktionen mit alter Revision werden verworfen; Import und finale Exportprüfung verwenden denselben Mutex. Die Importtransaktion liefert den tatsächlich gelöschten Timer an die UI zurück.

## Training und Ergebnis

- Intern bedeutet `completed = null`: Satz noch nicht bearbeitet; `false`: nicht ausgeführt; `true`: abgeschlossen. Beim Export werden sowohl `null` als auch `false` zu JSON `false`.
- Der Übungsstatus wird aus den geplanten Sätzen abgeleitet: alle abgeschlossen → **Abgeschlossen**, mindestens einer aber nicht alle → **Teilweise**, keiner → **Nicht ausgeführt**. Dadurch werden auch nie bearbeitete und übersprungene Übungen vollständig exportiert.
- Tatsächliche Wiederholungen/Sekunden dürfen 0 oder positiv sein; leere Werte bleiben `null`. RIR wird als 0–10 oder leer angenommen. RPE und Schmerz sind 0–10 oder `null`.
- Die Technik ist standardmäßig leer. Zulässig sind nur die fünf vorgegebenen Werte einschließlich leerem Text.
- Bei Wiederholungsübungen erzwingt Repository und Mapper `workSeconds = null`; bei Zeitübungen `reps = null`.
- Die Sitzungsdauer ist die Differenz der ISO-8601-Zeitpunkte mit Offset und umfasst Pausen sowie Zeit im Hintergrund. Timer selbst verwenden dagegen `elapsedRealtime`.
- Ein abgeschlossener Export erfordert einen Start. Ein ohne Start als ausgefallen markierter Plan besitzt keine Sitzungszeilen für Satz-Eingaben; der Mapper erzeugt trotzdem alle geplanten Übungen und Sätze mit `completed = false`.
- Gestartete Sitzungen benötigen vollständige lokale Übungs- und Satzzeilen. Fehlende Daten werden als Fehler gemeldet und nicht als „Nicht ausgeführt“ interpretiert. `ResultValidator` prüft zusätzlich ISO-Offsets, Zeitdifferenz, Statusableitung und sämtliche Wertebereiche vor jeder JSON-Kodierung.
- Der Export überschreibt keine nichtleeren Content-Ziele. File-Ziele werden zuerst vollständig in eine temporäre Datei geschrieben und danach atomar verschoben; ein Fehler lässt das alte Ziel unverändert. Content-Ziele verwenden eine einzige Gateway-Operation mit verpflichtenden Metadaten, `rw` ohne vorheriges Abschneiden und exklusivem `tryLock`; die Leerprüfung und das Schreiben erfolgen unter demselben Lock. Fehlende Metadaten, null/unlesbare Ziele, fehlende Lock-Unterstützung oder ein Race werden fail-closed mit einer deutschen Meldung abgelehnt. Da Android keinen generischen atomaren Replace für einzelne Document-URIs bietet, ist die Provider-Garantie ausdrücklich Teil der Exportvoraussetzung.

## Timer und Android

- Der Dienst nutzt `foregroundServiceType="specialUse"`, weil ein sportlicher Übungs-/Pausentimer keinem zweckgebundenen Standardtyp wie Medienwiedergabe oder Datensynchronisation entspricht. Manifest und Play Console müssen diesen Zweck bei einer Veröffentlichung erklären und prüfen lassen.
- Es gibt keine Boot-Berechtigung und keine Exakt-Alarm-Berechtigung. Der Dienst wird aus sichtbaren Nutzeraktionen gestartet und von Android mit `START_STICKY` neu gestartet, sofern das System ihn beendet.
- Laufende Endzeiten werden monoton gespeichert. Der Dienst schreibt Zustandswechsel und die verbleibende Sekunde in Room. Ein Prozessneustart verändert `elapsedRealtime` nicht. Eine persistente Kernel-`boot_id` erkennt Geräte-Neustarts; dann dient die Wanduhr-Endzeit als Fallback. Ist die Boot-ID fehlend oder nicht eindeutig lesbar, wird ebenfalls konservativ die Wanduhr verwendet, statt monotone Werte unterschiedlicher Boots zu vermischen.
- Jeder Timer-Start besitzt eine `TimerIdentity` aus `sessionId`, Planrevision und einer zufälligen `timerId`. Alle aktiven Service-Kommandos müssen diese Identität vollständig treffen; Benachrichtigungsaktionen enthalten sie ebenfalls. Die ViewModel-Aktionen laufen über eine FIFO-Warteschlange; die neue ID wird synchron beim Klick erzeugt, damit sofort folgende Pause-/Skip-/+15-s-Aktionen nicht die alte ID treffen. Automatische Timeränderungen und Trainingsänderungen committen gemeinsam in Room.
- Service-Kommandos und Ticks laufen serialisiert und ihre Revisionsprüfung sowie Schreibzugriffe in derselben Room-Transaktion. `stopSelfResult(startId)` verhindert, dass ein alter Stop einen neueren Start abbricht. Finish-Zustand und ein unabhängiger dauerhafter Outbox-Eintrag entstehen gemeinsam. SKIP oder ein neuer Timer löscht diesen Auftrag nicht; ein Reimport storniert ihn für die ersetzte Sessiongeneration. Planrevision, Signalausgabe und Bestätigung laufen in einer serialisierten Transaktion. Ein Abbruch vor dem Commit lässt den Auftrag pending; nach Ton vor Commit ist eine Wiederholung möglich. Die Finish-Benachrichtigung bleibt bis „Schließen“ oder einem neuen Start erhalten.
- Ton und Vibration sind zusätzliche Signale. Stummschaltung, fehlende Vibration-Hardware, Energieoptimierung oder Systementscheidungen können ihre Wahrnehmung beeinflussen.
- `minSdk 26` vermeidet Desugaring für `java.time`; `targetSdk 35` berücksichtigt Laufzeit-Benachrichtigungsberechtigung und typisierte Vordergrunddienste.

## Datenschutz und Beispiele

- Die App besitzt keine INTERNET-Berechtigung. Externe Anleitungslinks öffnen sich nur durch eine ausdrückliche Nutzeraktion in einer anderen App.
- Es gibt kein Backend, keine Konten, Werbung, Analyse-SDKs, Sheets-/Drive-Anbindung oder automatische Synchronisation. `allowBackup` ist deaktiviert.
- Die Beispieldateien nutzen das feste Datum 2026-01-12 und Zeitzonenoffset `+01:00`. `example.com`-Links sind ausschließlich reservierte Beispieladressen für das URL-Feld, keine behaupteten echten Anleitungen.
- Room-Schemaversion ist 5. Die Migration 1→2 ergänzt `bootId` und `planRevision` und füllt vorhandene Revisionen aus den Plänen; 2→3 ergänzt `timerId`, 3→4 erzeugt die unabhängige Tabelle `timer_signal_outbox` und markiert nicht eindeutig pendende Legacy-Finishs als bestätigt. Die Migration 4→5 erkennt sowohl die zwischenzeitliche Flag-Variante als auch die Outbox-Variante von v4. Nur ein ausdrücklich gesetztes Legacy-`finishSignalPending=1` bleibt pending; andere Legacy-Finishs werden als bestätigt gespeichert, damit sie nicht erneut tönen. Leere oder Whitespace-IDs erhalten bei Migration oder Restore eine persistente zufällige ID; alte leere Outbox-IDs werden generationsbezogen storniert. Die alte Flag-Spalte wird durch einen schemavalidierten Rebuild entfernt. Zukünftige Schemaänderungen benötigen ebenfalls Migrationen; es ist keine destruktive Migration konfiguriert.
- Beim Service-Restore bleibt ein vorhandener Pending-Auftrag mit gleicher Identität erhalten. Ein bereits FINISHED-Altstand ohne Outbox-Eintrag wird dagegen fail-closed als bestätigt eingetragen; ein echter RUNNING→FINISHED-Übergang erzeugt weiterhin einen neuen Pending-Auftrag. Vor jeder Ausgabe werden leere/Whitespace-IDs verworfen. Stornierungen veralteter Aufträge betreffen nur deren Planrevision, nicht eine neuere Generation mit derselben `sessionId`.
