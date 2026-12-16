# Lanista-Schnittstelle (so wie die App sie nutzt)

Rekonstruiert aus der ausgelieferten Lanista-Android-App (Paket `com.lanista.LanistaPhone`, Version 3558.5.42) und am 2026-12-16 mit einem eigenen Konto nur lesend geprüft. Die Lanista-App ist eine Capacitor/React-App; die GraphQL-Dokumente in `LanistaApi.kt` (`Queries`) entsprechen wörtlich denen der App.

Legende: **[B]** belegt (Code oder Live-Antwort), **[V]** Vermutung.

## Transport

- [B] Ein Endpunkt: `POST https://mobile.lanista-training.com/graphql`, Body `{operationName, query, variables}`, `Content-Type: application/json`.
- [B] Außer `content-type` und `authorization` sind keine Header nötig.

## Anmeldung

- [B] `mutation Login($email, $password, $bu: Int) { login(email, password, bu) { token } }`, ohne Authorization-Header. `bu` ist nur für manche Studios gesetzt (z. B. `95`), sonst `null`.
- [B] Alle weiteren Anfragen: Header `authorization: Bearer <token>` (Name kleingeschrieben).
- [B] Das Token ist ein JWT mit den Claims `exp`, `iat`, `resourceId`, `userBu`, `userId` und einer Laufzeit von 600 Tagen.
- [B] Es gibt keinen Refresh. Die Fehlermeldungen `invalid token`, `jwt expired` und `USER NOT FOUND` bedeuten: neu anmelden. Die App löscht dann das Token und zeigt den Login.

## Genutzte Operationen (nur lesend)

| Operation | Zweck |
|---|---|
| `ProtocollTimeline(group: DAY, limit, cursor)` | Tagesübersicht, absteigend sortiert, Paginierung über `nextCursor`/`hasMore` |
| `ProtocollDayDetails(date: "YYYY-MM-DD")` | alle Sätze eines Tages |
| `Exercise(exerciseId, language)` | Übungsname (`name`, `isCardio`) |
| `Measurements` | Messwerte, davon wird `weights[]` genutzt |

Die Lanista-App kennt außerdem `CreateProtocoll`, `CreateProtocollsForDay`, `CreateProtocolls`, `DeleteProtocoll`, `SaveWeight` und `DeleteWeight`. Eine Mutation zum Bearbeiten eines gespeicherten Satzes gibt es nicht. Diese App schreibt nie nach Lanista.

## Datenmodell

**TimelineItem**: `key, day, startDate, endDate` (alle `YYYY-MM-DD`, bei `DAY` identisch), `sets, days, workouts, weight` ([V] Tagesvolumen, Summe Last × Wiederholungen), `cardio, cardioSeconds, muscles[]` (IDs 1 bis 14).

**Protocoll** (ein Satz):

| Feld | Bedeutung |
|---|---|
| `id` | ID |
| `formated_date` | `YYYY-MM-DD`, Tag des Satzes |
| `execution_date` | Epoch-ms als String. Zeitpunkt, zu dem der Satz-Dialog geöffnet wurde, bleibt über mehrere Übungen gleich. Zeitzone ungeklärt (U2) |
| `last_change` | Epoch-ms als String, Speicherzeitpunkt. [V] echtes UTC |
| `repetitions` + `training_unit` | Menge: `0` Wiederholungen, `1` Sekunden, `2` Minuten, `3` Stunden |
| `weight` + `intensity_unit` | Intensität: `0` kg, `1` bpm, `2` km, `3` Watt, `4` km/h |
| `exercise_id`, `isEndurance`, `muscle`, `round` | Metadaten |

**Messwerte**: `weights[] {id, value (kg), record_date}`.

## Offene Fragen

| # | Frage | Stand |
|---|---|---|
| U2 | Zeitzone von `execution_date` | Widersprüchlich: an einem Tag passt Ortszeit, an einem anderen echtes UTC (1 h Unterschied). Die App nimmt deshalb `last_change` als Satzzeit, falls es auf denselben Tag fällt, sonst `execution_date` als Ortszeit |
| U5 | `cardio`, `cardioSeconds` | Noch nicht mit einem Ausdauertag geprüft |
| U6 | Einheiten der übrigen Messwerte | Unbekannt, werden nicht übertragen |
| U8 | Rate-Limits | Keine beobachtet. Die App wartet 500 ms zwischen Anfragen und fragt Details nur für geänderte Tage ab |
| U11 | `round` | War bei allen Sätzen `12`, vermutlich ein Planwert. Wird nicht übertragen |
