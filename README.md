# Lanista Sync

Android-App, die das eigene Trainingstagebuch aus **Lanista** nach **Health Connect** überträgt. Von dort lesen es Google Fit, Fitbit, Samsung Health und andere Apps.

> Inoffizielles Privatprojekt, nicht mit Lanista verbunden. Die App nutzt dieselbe Schnittstelle wie die Lanista-App, und zwar ausschließlich für das eigene Konto. Ändert Lanista seine App, kann der Sync ohne Vorwarnung ausfallen.

## Funktionen

- **Automatischer Sync** alle 6 Stunden, nur bei Netzverbindung, dazu „Jetzt synchronisieren“ per Knopf.
- **Ein Trainingstag = eine Trainingseinheit** in Health Connect: Krafttraining mit Segmenten pro Satz (Übungstyp, Wiederholungen), Distanzen, Körpergewicht. Was Health Connect nicht abbilden kann (z. B. die Last pro Satz in kg), steht als Text in den Notizen.
- **Nachvollziehbar:** Die App zeigt pro Tag, was aus Lanista kam, wie es in Health Connect gespeichert ist und was sich nicht übertragen lässt.
- **Vorschau (Dry Run):** zeigt, was übertragen würde, ohne etwas zu schreiben.
- **Änderungen und Löschungen** in Lanista werden übernommen, sparsam erkannt über die Tagesübersicht.
- **Optional: geschätzte Aktivkalorien** (standardmäßig aus, bewusst konservativ). Das Körpergewicht kommt aus Health Connect. Siehe [docs/MAPPING.md](docs/MAPPING.md#kalorien-optional-standard-aus).
- **Entwicklermodus:** Protokoll aller Anfragen (geschwärzt), Sync-Entscheidungen, Rohdaten, Inhalte des Tokens.

## Voraussetzungen

| | Version |
|---|---|
| Android auf dem Gerät | 9 (API 28) oder neuer, mit Health Connect |
| JDK zum Bauen | 17 oder neuer (getestet mit der JetBrains Runtime 25 aus Android Studio) |
| Android SDK | Plattform `android-37.2` (`compileSdk` 37.2, wird von Compose 1.13 verlangt) |

Der Gradle-Wrapper (Gradle 9.9.4) lädt alles Weitere selbst.

## Bauen und installieren

```bash
# einmalig, falls die Plattform fehlt
sdkmanager "platforms;android-37.2"

./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` mit `sdk.dir=…` legt Android Studio an. Ohne Android Studio reicht die Umgebungsvariable `ANDROID_HOME`.

## Benutzung

1. Mit dem Lanista-Konto anmelden. Die Studio-ID ist nur für manche Studios nötig (z. B. `95`).
2. In der Übersicht die Health-Connect-Berechtigungen erteilen. Die App braucht nur Schreibrechte für Training, Gewicht und Distanz. Lesen nur, wenn die Kalorienschätzung an ist.
3. Optional unter „Trainings“ die Vorschau laden, dann synchronisieren.
4. Unter „Einstellungen“ den Zeitraum wählen (7, 30 oder 90 Tage oder 1 Jahr). Ältere Tage in Health Connect bleiben unverändert.

## Datenschutz

- Das Passwort wird nur für die Anmeldung gesendet und nicht gespeichert.
- Das Anmelde-Token liegt verschlüsselt im Android Keystore (AES-256-GCM).
- Daten fließen nur zwischen Lanista und Health Connect auf dem Gerät. Es gibt keine eigenen Server, keine Analyse und keine Werbung.
- Das Debug-Protokoll schwärzt Token, `Bearer`-Werte und Passwortfelder, bevor es gespeichert oder geteilt wird.
- `allowBackup` ist aus.

## Aufbau

```
app/src/main/java/gdn/stieglitz/lanistasync/
├── data/        LanistaApi (GraphQL über Ktor), AppStore (DataStore + Keystore),
│                Ledger (was übertragen wurde), DebugLog
├── sync/        Mapper (Lanista → Health Connect, reine Funktionen), SyncEngine,
│                SyncWorker (WorkManager), HealthConnectGateway
└── ui/          Jetpack Compose, Material 3: Übersicht, Trainings, Einstellungen, Debug
```

Stack: Kotlin 2.5, AGP 9.5 (eingebautes Kotlin), Compose BOM 2026.12, Health Connect 1.1, WorkManager 2.12, DataStore 1.3, Ktor 3.6, kotlinx.serialization. Die Versionen stehen in [gradle/libs.versions.toml](gradle/libs.versions.toml).

Kein DI-Framework: `AppContainer` in `LanistaSyncApp.kt` verdrahtet die Abhängigkeiten von Hand.

## Tests

```bash
./gradlew lintDebug testDebugUnitTest
```

JVM-Unit-Tests für das Mapping und die Sync-Engine gegen ein simuliertes Lanista (Ktor `MockEngine`) und ein simuliertes Health Connect. Es gibt keine Anfragen an echte Server. Abgedeckt sind unter anderem Änderungserkennung, Löschungen, Zeitfenster, abgelaufenes Token, Vorschau ohne Schreiben, Kalorienschätzung und dass Passwort und Token nie im Protokoll landen.

## CI und Release (GitHub Actions)

| Workflow | Auslöser | Was passiert |
|---|---|---|
| [CI](.github/workflows/ci.yml) | Push auf `main`, Pull Requests, manuell | Gradle-Wrapper prüfen, Android-Lint (Warnungen gelten als Fehler), Unit-Tests mit Zusammenfassung im Lauf, Debug-APK als Artefakt (14 Tage) |
| [Release](.github/workflows/release.yml) | Tag `vX.Y.Z` | Lint, Tests, signiertes und mit R8 verkleinertes Release-APK, Signaturprüfung, GitHub-Release mit APK und SHA-256 |
| [Dependabot](.github/dependabot.yml) | wöchentlich | gebündelte Update-PRs für Gradle-Abhängigkeiten und Actions |

Die gemeinsame Einrichtung (JDK 21, Android SDK mit Plattform 37.2, Gradle-Cache) steckt in [.github/actions/setup](.github/actions/setup/action.yml).

### Release einrichten (einmalig)

1. Keystore erzeugen und **sicher aufbewahren**. Geht er verloren, lassen sich installierte Versionen nicht mehr aktualisieren:
   ```bash
   keytool -genkeypair -keystore release.jks -alias lanista-sync \
     -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Unter *Settings → Secrets and variables → Actions* vier Repository-Secrets anlegen:

   | Secret | Inhalt |
   |---|---|
   | `SIGNING_KEYSTORE_BASE64` | Ausgabe von `base64 -i release.jks` |
   | `SIGNING_STORE_PASSWORD` | Keystore-Passwort |
   | `SIGNING_KEY_ALIAS` | `lanista-sync` |
   | `SIGNING_KEY_PASSWORD` | Schlüssel-Passwort |

3. Release auslösen:
   ```bash
   git tag v0.2.0 && git push origin v0.2.0
   ```
   `versionName` wird `0.2.0`, `versionCode` wird `X*10000 + Y*100 + Z` (hier 200).

Lokal entsteht ohne diese Umgebungsvariablen ein unsigniertes Release-APK: `./gradlew assembleRelease`. Mit gesetzten `SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` und `SIGNING_KEY_PASSWORD` wird es signiert.

## Dokumentation

- [docs/API.md](docs/API.md): die genutzte Lanista-Schnittstelle, Datenmodell, offene Fragen.
- [docs/MAPPING.md](docs/MAPPING.md): wie Lanista-Daten in Health Connect abgebildet werden.

## App-Icon

Die Icon-Ressourcen in `app/src/main/res/drawable/ic_launcher_*.xml` werden von [tools/gen_icon.py](tools/gen_icon.py) erzeugt:

```bash
python3 tools/gen_icon.py app/src/main/res build/icon-preview
```

## Bekannte Grenzen

- Die Uhrzeiten der Sätze sind abgeleitet. Lanista speichert keine Satzdauer, und die Zeitzone von `execution_date` ist ungeklärt (siehe [docs/API.md](docs/API.md#offene-fragen)).
- Ausdauerdaten (Puls, Watt, Tempo) und Messwerte außer dem Gewicht sind noch nicht mit echten Daten getestet.
- Das Release-APK ist mit R8 verkleinert. Gebaut und signiert ist es geprüft, auf einem Gerät aber noch nicht ausprobiert. Sollte etwas fehlen, gehören Keep-Regeln nach `app/proguard-rules.pro`.

## Lizenz

[MIT](LICENSE). „Lanista“ ist ein Name des jeweiligen Rechteinhabers; dieses Projekt steht in keiner Verbindung zu ihm.
