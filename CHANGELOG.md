# Changelog

All notable changes to Gym Sync. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versions follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [0.3.0] - 2026-12-26

### Added

- Training details show a graph of heart rate, power, cadence, speed, incline and level of a cardio machine, with average and maximum. Touch it to see time and value. For trainings already transferred, the next sync adds it within the sync period.

## [0.2.0] - 2026-12-26

### Added

- Technogym as a second service next to Lanista: workouts with exercises, sets, distances and calories, and from cardio machines heart rate, power, cadence, speed, ascent and floors. Not yet tested with a real account.
- "Connected services" in the settings: connect, log in again and disconnect each service on its own. When disconnecting you choose whether the trainings already transferred stay in Health Connect or are deleted.
- Trainings that Lanista and Technogym both have are transferred once, from Technogym. The Lanista entry stays visible as a duplicate, and in the details of the training you can choose Lanista only or both instead.
- Trainings list with a filter for strength and endurance. Each training shows its kind, its service, and for endurance minutes, distance and calories.
- Training details show everything a cardio machine measured: power, heart rate, cadence, speed, incline, level, ascent, floors and calories, with average and maximum.
- Overview: minutes and distance of endurance trainings, and with several services the result of the last sync for each.

### Changed

- Lanista Sync is now called Gym Sync and has the package name `gdn.stieglitz.gymsync`. Android installs it as a new app, with a new login and settings. Remove the data of Lanista Sync from Health Connect first, otherwise trainings are in there twice: see [Moving from Lanista Sync](README.md#moving-from-lanista-sync). Gym Sync does not sync as long as the old app is installed. Files of a release are now named `gym-sync-*`.
- Lanista trainings are now called "Strength training", "Endurance" or "Strength and endurance" in Health Connect instead of "Lanista", in the system language. After a change of the language, "Rewrite whole period" in the settings updates the trainings already transferred.
- The preview moved from the trainings to the settings. How a training is stored in Health Connect, and what did not fit there, opens with a tap in its details.
- The setup guide goes through the services one by one, each optional, and asks only for the Health Connect permissions they need. The app can be opened without any service.
- An expired login no longer locks the app: the overview asks for a new login, everything else stays usable.
- For Technogym, email and password are stored encrypted on the device, after you agree. Lanista still keeps only a login token.

## [0.1.1] - 2026-12-18

### Changed

- Tapping a day under "Recently transferred" in the overview opens its details right there instead of switching to the trainings tab.

### Fixed

- Days transferred by a very early version showed "Type 0" as the exercise type in "What's in Health Connect". They now say that the type was not recorded; the next sync restores it for the days in the sync period.

## [0.1.0] - 2026-12-17

### Added

- Lanista training diary to Health Connect: automatic and manual sync, preview, developer mode, German and English UI.
- Own design: brand colour palette in light and dark, Manrope typeface, consistent cards and spacing.
- New app icon and own illustrations for the sync status, empty lists and Health Connect setup.
- Animated illustrations: data travels to Health Connect while syncing, a check draws itself on success, the icon fills its ring on the login screen. They respect the system animation setting.
- Animated splash screen: the ring fills around the dumbbell, then the app fades in. It stays until the theme and login state are loaded, so there is no flash of the wrong screen.
- Motion: tabs slide in from the side you tapped, numbers count up, the sync status and button change smoothly, list entries move into place, cards respond to touch. All of it follows the system animation setting.
- Redesigned overview: status card with illustration and a large sync button, a strip of the last 30 days, stats with icons. Stats appear once something was transferred.
- First-run guide after the first login: what the app does, Health Connect permissions, first sync.
- Settings in clear groups with icons: sync, Health Connect, calories, appearance, account, about. The about section links to the privacy policy, website, source code, issue tracker and changelog, and lists the open source licences.
- Developer mode is no longer in the regular settings: tap the version seven times to switch it on.
- Accessibility: section titles are headings for TalkBack, switch rows are a single target, and the sync status is announced when it changes.
- Releases also produce a signed App Bundle for Google Play; build and publish run as separate jobs with the least permissions.
- Project website (German and English) with the privacy policy, and Google Play graphics rendered from the real screens.
- The first-run guide fits small screens: the illustration shrinks so the buttons stay visible.
- Google Play store listing in German and English, prepared for later; the app is distributed as a signed APK in the GitHub releases for now.
- Month headers stay visible while scrolling through the trainings.
- Appearance settings: light, dark or system theme, and optional wallpaper colours (Android 12 and later).

### Changed


[Unreleased]: https://github.com/kvn-stgl/lanista-sync/compare/v0.3.0...HEAD
[0.3.0]: https://github.com/kvn-stgl/lanista-sync/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/kvn-stgl/lanista-sync/compare/v0.1.1...v0.2.0
[0.1.1]: https://github.com/kvn-stgl/lanista-sync/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/kvn-stgl/lanista-sync/releases/tag/v0.1.0
