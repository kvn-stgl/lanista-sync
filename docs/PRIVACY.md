---
permalink: /privacy/
title: Gym Sync privacy policy
---

# Privacy policy

*Effective December 26, 2026. [Deutsche Fassung](de/)*

Gym Sync copies your own trainings from the services you connect, Lanista and Technogym, to Health Connect on your phone. This page lists exactly what it reads, why, and where the data goes. It is also the privacy policy for distribution through Google Play.

Gym Sync is an unofficial personal project and not affiliated with Lanista or Technogym. It was called Lanista Sync before.

## Summary

- Gym Sync has **no server of its own**: no developer account, no analytics, no crash reporting, no ads.
- Data flows only **between the services you connect and Health Connect on your device**. Each service is optional.
- Gym Sync **never writes to Lanista or Technogym**. It only reads your own trainings there.
- In Health Connect, Gym Sync writes your trainings and **only changes or deletes records it wrote itself**. It reads only your body weight, and only if you allow it.

## Lanista

To log in, Gym Sync sends your email address, your password and, for some studios, the studio ID to Lanista (`mobile.lanista-training.com`) over HTTPS. **The password is not stored.** Lanista returns a login token; Gym Sync keeps it on the device, encrypted with AES-256-GCM under a key in the Android Keystore that never leaves the device.

With that token, Gym Sync reads from your Lanista account: your training days, the exercises and sets (repetitions, loads, durations, distances) and your body weight entries. It sends nothing else to Lanista and changes nothing there. For the data Lanista holds, Lanista's own privacy policy applies.

## Technogym

Only if you connect Technogym: to log in, Gym Sync sends your email address and your password to Technogym (`core.mywellness.com` and `services.mywellness.com`, Technogym's mywellness service) over HTTPS. Such a login lasts only one hour, so the app has to log in again for every automatic sync. **For this, email address and password are stored on the device**, encrypted in the same way as the Lanista token. The app asks for your consent before you log in, and disconnecting Technogym deletes both.

Gym Sync reads your training history from your Technogym account: the workouts with exercises and sets, durations, distances and calories, and what cardio machines record during a workout, such as heart rate, power, speed, cadence, incline, level, ascent and floors. It changes nothing there. For the data Technogym holds, Technogym's own privacy policy applies.

## Health Connect permissions

The app asks only for what the connected services need. The optional types are left out if you do not allow them.

| Permission | Used for | Required |
|---|---|---|
| `WRITE_EXERCISE` | Your trainings as exercise sessions, with the sets as segments | Yes |
| `WRITE_WEIGHT` | Body weight entries from Lanista | No |
| `WRITE_DISTANCE` | Distances of endurance exercises | Yes |
| `WRITE_ACTIVE_CALORIES_BURNED` | Calories reported by Technogym; for Lanista an estimate per training day, only if you turn it on | No |
| `WRITE_HEART_RATE` | Heart rate during a Technogym workout | No |
| `WRITE_POWER` | Power on Technogym cardio machines | No |
| `WRITE_SPEED` | Speed on Technogym cardio machines | No |
| `WRITE_STEPS` | Step cadence on Technogym cardio machines | No |
| `WRITE_ELEVATION_GAINED` | Ascent on Technogym cardio machines | No |
| `WRITE_FLOORS_CLIMBED` | Floors on Technogym stair climbers | No |
| `READ_WEIGHT` | Showing your latest body weight; the basis of the optional calorie estimate | No |
| `READ_HEALTH_DATA_IN_BACKGROUND` | Reading the body weight during the automatic sync, only for the calorie estimate | No |

Gym Sync also checks on the device whether its predecessor Lanista Sync is still installed, to avoid duplicate trainings. The result is neither stored nor sent.

Gym Sync reads no other data from Health Connect. All permissions can be revoked at any time in the Health Connect settings.

### Limited use

The use of information received from Health Connect adheres to the [Health Connect Permissions policy](https://support.google.com/googleplay/android-developer/answer/12991134), including the Limited Use requirements. Gym Sync uses health data only to transfer your trainings and to show them to you. It does not sell it, does not use it for advertising, does not transfer it to anyone, and no human reads it.

## Data on the device

In its private storage, Gym Sync keeps:

- the encrypted Lanista login token;
- the encrypted Technogym email address and password, if you connect Technogym;
- your settings (sync period, appearance, calorie estimate on or off);
- a record of the transferred trainings (exercises, sets, averages and the course over time of the machine values, such as heart rate, and how they were written to Health Connect), to detect changes in the services and to show you what was transferred;
- the last body weight read from Health Connect, for the calorie estimate during the automatic sync;
- a diagnostic log of at most the last 1,000 events and at most 1 MB (requests to the services and sync decisions), with passwords and tokens removed. You can view it in developer mode.

Backups are turned off for the app, so none of this ends up in a cloud backup. **Disconnecting** a service deletes its login. You choose whether the trainings already transferred from it stay in Health Connect (the default) or are deleted too. **Uninstalling** the app deletes everything it stored. Data already written to Health Connect stays there until you delete it in Health Connect.

## Network

Gym Sync connects only to the services you connect: Lanista (`mobile.lanista-training.com`) and Technogym (`core.mywellness.com`, `services.mywellness.com`), over HTTPS. The automatic sync runs about every six hours, and only with a network connection.

## Sharing

Gym Sync shares no data. Other apps see the trainings in Health Connect only if you grant them access there.

## Children

Gym Sync is not directed at children.

## Changes

Changes to this policy are published on this page with a new date. Earlier versions are in the [history of the repository](https://github.com/kvn-stgl/lanista-sync/commits/main/docs/PRIVACY.md).

## Contact

Questions and requests: [open an issue on GitHub](https://github.com/kvn-stgl/lanista-sync/issues) or use the contact address in the Google Play listing.
