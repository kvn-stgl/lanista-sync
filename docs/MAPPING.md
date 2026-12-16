# Mapping Lanista → Health Connect

Umgesetzt in `app/src/main/java/gdn/stieglitz/lanistasync/sync/Mapper.kt` (reine Funktionen, getestet in `MapperTest` und `SyncEngineTest`). Datenmodell der Quelle: [API.md](API.md).

## Idempotenz

Jeder Record trägt `metadata.clientRecordId` und als `clientRecordVersion` den Zeitpunkt des Sync-Laufs. Health Connect ersetzt damit vorhandene Records, statt Duplikate anzulegen.

| Record | `clientRecordId` |
|---|---|
| Trainingseinheit | `lanista-day-<YYYY-MM-DD>` |
| Distanz | `lanista-dist-<Satz-ID>` |
| Körpergewicht | `lanista-weight-<Lanista-ID>` |
| Aktivkalorien (optional) | `lanista-kcal-<YYYY-MM-DD>` |

## Abgebildete Felder

| Lanista | Health Connect | Regel |
|---|---|---|
| alle Sätze eines Tages | `ExerciseSessionRecord`, 1 pro Tag, Titel „Lanista“ | `EXERCISE_TYPE_STRENGTH_TRAINING`. Sind alle Sätze Ausdauer: `EXERCISE_TYPE_OTHER_WORKOUT` ohne Segmente |
| Satzzeit | `segments[].startTime` | `last_change`, falls am selben Tag, sonst `execution_date` als Ortszeit (U2). Segmente überlappen nie |
| Satzdauer | `segments[].endTime` | `training_unit` 1/2/3: Menge in s/min/h. Bei Wiederholungen **45 s angenommen**, weil Lanista keine Dauer speichert |
| `repetitions` bei `training_unit = 0` | `segments[].repetitions` | 1:1 |
| Übungsname | `segments[].segmentType` | Schlüsselwörter DE/EN (z. B. „Bankdrücken“ → `BENCH_PRESS`, „Kniebeuge“ → `SQUAT`), sonst `WEIGHTLIFTING`. „Rudern“ bleibt bewusst `WEIGHTLIFTING`, weil `ROWING_MACHINE` ein Ergometer ist |
| `weight` bei `intensity_unit = 2` (km) | `DistanceRecord` | km × 1000 → m, Zeitraum des Satzes |
| `Measurements.weights[]` | `WeightRecord` | kg 1:1, um 08:00 Ortszeit (Uhrzeit unbekannt), nur 0 bis 1000 kg |

## Nicht abbildbar

| Lanista | Grund | Umgang |
|---|---|---|
| Last pro Satz (kg) | `ExerciseSegment` hat kein Gewichtsfeld | als Text in den Session-Notizen (max. 1000 Zeichen) |
| Puls, Watt, km/h pro Satz | ein einzelner Wert pro Satz, keine Messreihe | in den Notizen |
| `muscle`, `muscles` | Health Connect kennt keine Muskelgruppen | entfällt |
| `round` | Bedeutung unklar (U11) | entfällt |

Die App zeigt diese Punkte pro Tag in der Detailansicht unter „Nicht in Health Connect abbildbar“.

## Änderungen und Löschungen

- Geändert wird anhand eines Fingerabdrucks pro Tag aus der Tagesübersicht (`sets|weight|cardio|cardioSeconds|workouts`). Nur für geänderte Tage werden die Sätze abgefragt.
- Verschwindet ein Tag im gewählten Zeitraum aus Lanista, löscht die App ihre Records dieses Tages. Tage außerhalb des Zeitraums bleiben unangetastet.
- Die App löscht ausschließlich Records mit eigener `clientRecordId`.
- „Zeitraum neu schreiben“ schreibt alle Tage im Zeitraum neu, behält aber den Zustand. So werden auch dabei in Lanista gelöschte Tage entfernt.
- „Eigene Daten entfernen und zurücksetzen“ (Debug-Tab) löscht zuerst alle Records, die die App geschrieben hat, und leert erst dann Zustand und Protokoll.
- Sync-Läufe (automatisch, „Jetzt synchronisieren“, Vorschau) laufen nie gleichzeitig.

## Unplausible Werte

Ein fehlerhafter Satz stoppt nie den ganzen Sync. Betroffene Werte werden ausgelassen oder begrenzt und in der Detailansicht des Tages sowie im Debug-Protokoll genannt:

| Fall | Umgang |
|---|---|
| Distanz über 1000 km (Grenze von Health Connect) | Distanz wird nicht übertragen, der Satz bleibt in der Einheit |
| Satzdauer über 6 h (vermutlich Tippfehler) | auf 6 h begrenzt |
| Satz ganz ohne Datum | Tag aus der Übersicht, 12:00 Uhr |
| Tag lässt sich trotzdem nicht abbilden | Tag wird übersprungen und beim nächsten Lauf erneut versucht, alle anderen Tage werden übertragen |

## Kalorien (optional, Standard: aus)

Lanista liefert keinen Energiewert. Auf Wunsch schreibt die App eine **Schätzung** (Einstellungen, „Kalorien schätzen“).

| Ziel | Quelle | Regel |
|---|---|---|
| `ActiveCaloriesBurnedRecord`, Zeitraum = Trainingseinheit | Körpergewicht: neuester `WeightRecord` in Health Connect (beliebige App); Dauer aus den Satzzeiten | kcal = (MET - 1) × kg × aktive Stunden, abgerundet |

Bewusst konservativ (Annahmen, keine Messung):
- MET 3,0 für Krafttraining, 5,0 für reine Ausdauertage. Das Compendium of Physical Activities nennt für Krafttraining mit mehreren Übungen 3,5.
- „- 1“ zieht den Ruheumsatz ab, weil der Record nur den Mehrverbrauch enthält.
- Aktive Zeit = Satzdauern plus höchstens 180 s Pause je Satz.
- Ohne Gewicht keine Schätzung: Records unveränderter Tage bleiben, ein Record eines in Lanista geänderten Tages wird gelöscht, weil sein Zeitraum nicht mehr stimmt.
- Schalter aus: alle `lanista-kcal-*` werden gelöscht. Fehlt dafür das Schreibrecht, merkt sich die App die Records und löscht sie, sobald das Recht wieder da ist; der übrige Sync läuft normal.
- Lesen im Hintergrund braucht `READ_HEALTH_DATA_IN_BACKGROUND`. Fehlt sie, nutzt der Hintergrund-Sync das zuletzt im Vordergrund gelesene Gewicht.
- Health Connect gibt nur Daten bis 30 Tage vor der ersten Freigabe heraus.
- Schreibt eine Uhr für denselben Zeitraum selbst Kalorien, können sie doppelt gezählt werden.
