# Changelog

All notable changes to Pensum. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versions follow [Semantic Versioning](https://semver.org/).

## [Unreleased]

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
- Google Play store listing in German and English; tagged releases upload the bundle and listing to the internal test track.
- Month headers stay visible while scrolling through the trainings.
- Appearance settings: light, dark or system theme, and optional wallpaper colours (Android 12 and later).

### Changed

- The app is now called **Pensum** (formerly Lanista Sync). The application ID stays the same, so updates and existing Health Connect records are not affected.

[Unreleased]: https://github.com/kvn-stgl/pensum/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/kvn-stgl/pensum/releases/tag/v0.1.0
