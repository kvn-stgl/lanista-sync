---
permalink: /privacy/
title: Lanista Sync privacy policy
---

# Privacy policy

*Effective December 17, 2026. [Deutsche Fassung](de/)*

Lanista Sync copies the training diary of your own Lanista account to Health Connect on your phone. This page lists exactly what it reads, why, and where the data goes. It is also the privacy policy for distribution through Google Play.

Lanista Sync is an unofficial personal project and not affiliated with Lanista.

## Summary

- Lanista Sync has **no server of its own**: no developer account, no analytics, no crash reporting, no ads.
- Data flows only **between Lanista and Health Connect on your device**.
- Lanista Sync **never writes to Lanista**. It only reads your own training diary there.
- In Health Connect, Lanista Sync writes your trainings and **only changes or deletes records it wrote itself**. It reads only your body weight, and only if you allow it.

## Lanista

To log in, Lanista Sync sends your email address, your password and, for some studios, the studio ID to Lanista (`mobile.lanista-training.com`) over HTTPS. **The password is not stored.** Lanista returns a login token; Lanista Sync keeps it on the device, encrypted with AES-256-GCM under a key in the Android Keystore that never leaves the device.

With that token, Lanista Sync reads from your Lanista account: your training days, the exercises and sets (repetitions, loads, durations, distances) and your body weight entries. It sends nothing else to Lanista and changes nothing there. For the data Lanista holds, Lanista's own privacy policy applies.

## Health Connect permissions

| Permission | Used for | Required |
|---|---|---|
| `WRITE_EXERCISE` | Each training day as one exercise session, with the sets as segments | Yes |
| `WRITE_WEIGHT` | Body weight entries from Lanista | Yes |
| `WRITE_DISTANCE` | Distances of endurance exercises | Yes |
| `WRITE_ACTIVE_CALORIES_BURNED` | An estimate of active calories per training day, only if you turn it on | No |
| `READ_WEIGHT` | Showing your latest body weight; the basis of the optional calorie estimate | No |
| `READ_HEALTH_DATA_IN_BACKGROUND` | Reading the body weight during the automatic sync, only for the calorie estimate | No |

Lanista Sync reads no other data from Health Connect. All permissions can be revoked at any time in the Health Connect settings.

### Limited use

The use of information received from Health Connect adheres to the [Health Connect Permissions policy](https://support.google.com/googleplay/android-developer/answer/12991134), including the Limited Use requirements. Lanista Sync uses health data only to transfer your trainings and to show them to you. It does not sell it, does not use it for advertising, does not transfer it to anyone, and no human reads it.

## Data on the device

In its private storage, Lanista Sync keeps:

- the encrypted Lanista login token;
- your settings (sync period, appearance, calorie estimate on or off);
- a record of the transferred days (exercises, sets and how they were written to Health Connect), to detect changes in Lanista and to show you what was transferred;
- the last body weight read from Health Connect, for the calorie estimate during the automatic sync;
- a diagnostic log of at most the last 1,000 events and at most 1 MB (requests to Lanista and sync decisions), with passwords and tokens removed. You can view it in developer mode.

Backups are turned off for the app, so none of this ends up in a cloud backup. **Logging out** deletes the login token. **Uninstalling** the app deletes everything it stored. Data already written to Health Connect stays there until you delete it in Health Connect.

## Network

Lanista Sync connects only to Lanista (`mobile.lanista-training.com`), over HTTPS. The automatic sync runs about every six hours, and only with a network connection.

## Sharing

Lanista Sync shares no data. Other apps see the trainings in Health Connect only if you grant them access there.

## Children

Lanista Sync is not directed at children.

## Changes

Changes to this policy are published on this page with a new date. Earlier versions are in the [history of the repository](https://github.com/kvn-stgl/lanista-sync/commits/main/docs/PRIVACY.md).

## Contact

Questions and requests: [open an issue on GitHub](https://github.com/kvn-stgl/lanista-sync/issues) or use the contact address in the Google Play listing.
