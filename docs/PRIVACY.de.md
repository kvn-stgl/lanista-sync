---
permalink: /privacy/de/
title: Lanista Sync Datenschutzerklärung
lang: de
---

# Datenschutzerklärung

*Gültig ab 17. Dezember 2026. [English version](../)*

Lanista Sync überträgt das Trainingstagebuch deines eigenen Lanista-Kontos nach Health Connect auf deinem Handy. Diese Seite sagt genau, was die App liest, wozu, und wohin die Daten gehen. Sie ist auch die Datenschutzerklärung für den Vertrieb über Google Play.

Lanista Sync ist ein inoffizielles privates Projekt und nicht mit Lanista verbunden.

## Zusammenfassung

- Lanista Sync hat **keinen eigenen Server**: kein Konto beim Entwickler, keine Analyse, keine Absturzberichte, keine Werbung.
- Daten fließen nur **zwischen Lanista und Health Connect auf deinem Gerät**.
- Lanista Sync **schreibt nie in Lanista**. Es liest dort nur dein eigenes Trainingstagebuch.
- In Health Connect schreibt Lanista Sync deine Trainings und **ändert oder löscht nur Einträge, die es selbst geschrieben hat**. Lesen will es nur dein Körpergewicht, und nur wenn du es erlaubst.

## Lanista

Zur Anmeldung schickt Lanista Sync deine E-Mail-Adresse, dein Passwort und bei manchen Studios die Studio-ID per HTTPS an Lanista (`mobile.lanista-training.com`). **Das Passwort wird nicht gespeichert.** Lanista gibt ein Anmelde-Token zurück; Lanista Sync behält es auf dem Gerät, verschlüsselt mit AES-256-GCM unter einem Schlüssel im Android Keystore, der das Gerät nie verlässt.

Mit diesem Token liest Lanista Sync aus deinem Lanista-Konto: deine Trainingstage, die Übungen und Sätze (Wiederholungen, Gewichte, Dauer, Strecken) und deine Körpergewichtseinträge. Es schickt nichts weiter an Lanista und ändert dort nichts. Für die Daten, die Lanista speichert, gilt die Datenschutzerklärung von Lanista.

## Berechtigungen in Health Connect

| Berechtigung | Wofür | Nötig |
|---|---|---|
| `WRITE_EXERCISE` | Jeder Trainingstag als eine Trainingseinheit, die Sätze als Abschnitte | Ja |
| `WRITE_WEIGHT` | Körpergewichtseinträge aus Lanista | Ja |
| `WRITE_DISTANCE` | Strecken von Ausdauerübungen | Ja |
| `WRITE_ACTIVE_CALORIES_BURNED` | Eine Schätzung der aktiven Kalorien je Trainingstag, nur wenn du sie einschaltest | Nein |
| `READ_WEIGHT` | Anzeige deines letzten Körpergewichts; Grundlage der optionalen Kalorienschätzung | Nein |
| `READ_HEALTH_DATA_IN_BACKGROUND` | Lesen des Körpergewichts beim automatischen Sync, nur für die Kalorienschätzung | Nein |

Andere Daten liest Lanista Sync nicht aus Health Connect. Alle Berechtigungen kannst du jederzeit in den Einstellungen von Health Connect widerrufen.

### Eingeschränkte Nutzung

Die Nutzung der Daten aus Health Connect folgt der [Richtlinie für Health-Connect-Berechtigungen](https://support.google.com/googleplay/android-developer/answer/12991134), einschließlich der Anforderungen zur eingeschränkten Nutzung (Limited Use). Lanista Sync verwendet Gesundheitsdaten nur, um deine Trainings zu übertragen und dir anzuzeigen. Es verkauft sie nicht, nutzt sie nicht für Werbung, gibt sie an niemanden weiter, und kein Mensch liest sie.

## Daten auf dem Gerät

Im privaten Speicher der App liegen:

- das verschlüsselte Anmelde-Token für Lanista;
- deine Einstellungen (Zeitraum, Darstellung, Kalorienschätzung an oder aus);
- ein Protokoll der übertragenen Tage (Übungen, Sätze und wie sie in Health Connect stehen), um Änderungen in Lanista zu erkennen und dir zu zeigen, was übertragen wurde;
- das zuletzt aus Health Connect gelesene Körpergewicht, für die Kalorienschätzung beim automatischen Sync;
- ein Diagnoseprotokoll mit höchstens den letzten 1.000 Ereignissen und höchstens 1 MB (Anfragen an Lanista und Sync-Entscheidungen), ohne Passwörter und Tokens. Du kannst es im Entwicklermodus ansehen.

Backups sind für die App ausgeschaltet; nichts davon landet in einer Cloud-Sicherung. **Abmelden** löscht das Anmelde-Token. **Deinstallieren** löscht alles, was die App gespeichert hat. Daten, die schon in Health Connect stehen, bleiben dort, bis du sie in Health Connect löschst.

## Netzwerk

Lanista Sync verbindet sich nur mit Lanista (`mobile.lanista-training.com`), per HTTPS. Der automatische Sync läuft etwa alle sechs Stunden und nur mit Netzverbindung.

## Weitergabe

Lanista Sync gibt keine Daten weiter. Andere Apps sehen die Trainings in Health Connect nur, wenn du ihnen dort Zugriff gibst.

## Kinder

Lanista Sync richtet sich nicht an Kinder.

## Änderungen

Änderungen an dieser Erklärung erscheinen auf dieser Seite mit neuem Datum. Frühere Fassungen stehen in der [Historie des Repositorys](https://github.com/kvn-stgl/lanista-sync/commits/main/docs/PRIVACY.de.md).

## Kontakt

Fragen und Anliegen: [Issue auf GitHub anlegen](https://github.com/kvn-stgl/lanista-sync/issues) oder die Kontaktadresse im Google-Play-Eintrag nutzen.
