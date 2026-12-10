# Contributing to Murmur

Thanks for helping make Murmur better. Murmur is an open-source project by
[DigiInn360](https://digiinn360.com).

## Before you start

- **Bugs:** open an issue with the bug template. Include your Murmur version, Android version and device.
- **Features:** open an issue to discuss it first, so nobody spends time on a change that will not be merged.
- **Security issues:** follow [SECURITY.md](SECURITY.md), not a public issue.

## Development

1. Install JDK 17+ and the Android SDK (platform 35), or use Android Studio.
2. `./gradlew :app:assembleDebug` builds the app; `./gradlew :app:lintDebug` runs lint.
3. Test on a real device or emulator: start monitoring, open a few apps, block one, and check the board.

## Rules for changes

- **Nothing leaves the phone.** Do not add analytics, crash reporting SDKs, ads, accounts or any
  network call other than forwarding the user's own traffic and downloading the threat lists the
  user enabled. Changes that add one will not be merged.
- Keep the plain-language default view simple; put expert detail behind Pro mode.
- Follow the design system in [DESIGN.md](DESIGN.md): signal colours mean one thing each
  (green = live/allowed, red = cancelled/blocked, amber = threat only).
- User-facing text goes in `app/src/main/res/values/strings_*.xml`.
- Kotlin: follow the official Kotlin style; keep the capture engine (`core/vpn`, `core/net`)
  free of Android UI code.
- One topic per pull request, with a short description of what changed and how you tested it.
  Screenshots for UI changes, please.

## Licence of contributions

By submitting a pull request you agree that your contribution is licensed under the
[Apache License 2.0](LICENSE), like the rest of the project.

## Conduct

Be respectful. Harassment or abuse of any kind is not welcome in issues, pull requests or
discussions, and maintainers may remove such content and block those responsible.
