<p align="center">
  <a href="https://digiinn360.com"><img src="docs/banner.png" alt="Murmur by DigiInn360: no-root firewall and network monitor for Android" width="100%"></a>
</p>

<h1 align="center">Murmur by DigiInn360</h1>

<p align="center">
  <b>A no-root firewall, network monitor and threat detector for Android.</b><br>
  See every connection your apps make. Silence any of them with one tap. Nothing leaves your phone.
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: Apache 2.0" src="https://img.shields.io/badge/license-Apache%202.0-001733?style=flat-square"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-001733?style=flat-square&logo=android&logoColor=3DDC97">
  <img alt="No root" src="https://img.shields.io/badge/root-not%20needed-DB000A?style=flat-square">
  <img alt="Kotlin + Jetpack Compose" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-001733?style=flat-square&logo=kotlin">
  <a href="https://github.com/DigiInn360/MurMur---NoRoot-Firewall/actions"><img alt="Build" src="https://img.shields.io/github/actions/workflow/status/DigiInn360/MurMur---NoRoot-Firewall/android.yml?branch=main&style=flat-square&label=build"></a>
  <a href="https://digiinn360.com"><img alt="Made by DigiInn360" src="https://img.shields.io/badge/made%20by-DigiInn360-DB000A?style=flat-square"></a>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#install">Install</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="PRIVACY.md">Privacy</a> ·
  <a href="#about-digiinn360">About DigiInn360</a>
</p>

---

Every app on your phone is talking. Murmur listens to that quiet network chatter, **without root**, and lays it out like a departure board at an airport: which app is leaving, where it is going, how much it carries, and whether the destination is known to be bad. Tap once and that app stays home.

Murmur is built and maintained by **[DigiInn360](https://digiinn360.com)**, a PK-CERT empanelled cybersecurity company in Islamabad, Pakistan. We are releasing it as open source so that anyone can use it, read exactly what it does with their traffic, and build on it.

## Features

### For everyone
- **Live departure board.** Every connection your apps make, as it happens: app, destination domain, port, protocol, data moved and status (`LIVE`, `DONE`, `CANCELLED`, `THREAT`).
- **One-tap firewall.** Block any app from the internet, or allow it back, from the board, the app list or a connection's ticket.
- **Lockdown.** Keep newly installed apps offline until you decide to trust them.
- **DigiInn360 Shield.** Optional threat detection that checks every destination against public threat-intelligence lists on your phone and can cancel those connections before they start.
- **Plain-language stats.** Top apps, top destinations, departures per minute, allowed vs cancelled, and a session summary you can share.
- **Quick Settings tile** and a persistent notification to start or stop monitoring from anywhere; optional start on boot.
- **Dark by default.** A night-board theme in DigiInn360 navy, with a light "day board" you can switch to in Settings.

### Pro mode (for security professionals)
- Full connection detail: IP addresses, ports, protocol, owning UID, timings, packet and byte counts.
- The first bytes of outgoing payload as hex/ASCII, TLS SNI and HTTP Host sniffing.
- **PCAP and PCAPNG export** you can open in Wireshark, recorded on the phone without a PC.
- Rules per domain, timed rules, rules per network type (Wi-Fi / mobile) and screen-off rules.
- Custom DNS (Cloudflare, Quad9, Google, AdGuard or your own) and export/import of all settings.

### Threat intelligence sources
DigiInn360 Shield can use these public lists. Each one can be turned on or off, and they are downloaded straight from their publishers:

| List | Publisher | Catches |
|---|---|---|
| URLhaus malware domains | abuse.ch via malware-filter | Sites spreading malware |
| Phishing Army | phishing.army | Phishing and credential theft |
| Feodo Tracker botnet servers | abuse.ch | Botnet command-and-control |
| Emerging Threats compromised IPs | Proofpoint ET | Known-compromised hosts |
| Spamhaus DROP | Spamhaus | Hijacked address ranges (off by default) |

## Screenshots

| Welcome | Pro mode | VPN disclosure | Departure board |
|---|---|---|---|
| <img src="docs/screenshots/01_welcome.png" width="200"> | <img src="docs/screenshots/02_mode.png" width="200"> | <img src="docs/screenshots/03_disclosure.png" width="200"> | <img src="docs/screenshots/04_board.png" width="200"> |

| Cancelled departures | Connection ticket | Apps firewall | DigiInn360 Shield |
|---|---|---|---|
| <img src="docs/screenshots/05_board_cancelled.png" width="200"> | <img src="docs/screenshots/06_detail_cancelled.png" width="200"> | <img src="docs/screenshots/09_apps.png" width="200"> | <img src="docs/screenshots/10_shield.png" width="200"> |

| Threat lists | Session stats | Departures per minute | Settings and About |
|---|---|---|---|
| <img src="docs/screenshots/11_shield_lists.png" width="200"> | <img src="docs/screenshots/12_stats.png" width="200"> | <img src="docs/screenshots/13_stats_chart.png" width="200"> | <img src="docs/screenshots/15_settings_about.png" width="200"> |

## Install

- **APK:** download the latest `.apk` from [Releases](https://github.com/DigiInn360/MurMur---NoRoot-Firewall/releases), open it on your phone and allow installs from that source.
- **Google Play:** coming soon as *Murmur by DigiInn360* (`com.digiinn360.murmur`).

On first launch Murmur explains exactly how it uses Android's VPN before Android asks for VPN permission. Only one VPN can be active at a time, so turn off any other VPN first. On phones that kill background apps aggressively (Xiaomi, Oppo, Vivo, Samsung and others), use **Settings → Battery optimisation** in Murmur to keep monitoring running.

Requires Android 8.0 (API 26) or newer. No root, no account, no ads.

## How it works

```
 apps ──► Android VpnService (local tun) ──► Murmur capture engine ──► protected sockets ──► internet
                                              │
                                              ├─ owner lookup (which app?)
                                              ├─ DNS / TLS SNI / HTTP Host  →  destination name
                                              ├─ firewall rules + DigiInn360 Shield lists  →  allow / cancel
                                              └─ live board, stats, PCAP recorder (all on-device)
```

- Murmur creates a **local** VPN with Android's `VpnService`. There is no remote VPN server: traffic is read from the tun interface and forwarded by a user-space TCP/UDP engine written in Kotlin, through sockets that are excluded from the VPN.
- The owning app of each connection comes from `ConnectivityManager.getConnectionOwnerUid` (Android 10+) or `/proc/net` on older versions.
- DNS answers are remembered so IP addresses can be shown as domain names; TLS SNI and HTTP Host fill in the rest.
- Blocked connections are refused locally, so the app sees a failed connection and the data never leaves.
- **Murmur does not decrypt HTTPS/TLS** and cannot read encrypted content.
- Everything is stored in the app's private storage and excluded from cloud backup. Read the [privacy policy](PRIVACY.md).

Known limits: ICMP (ping) cannot be forwarded without root, and threat lists refresh while the app is running.

## Build from source

Requirements: JDK 17 or newer and the Android SDK (platform 35).

```sh
git clone https://github.com/DigiInn360/MurMur---NoRoot-Firewall.git
cd MurMur---NoRoot-Firewall
./gradlew :app:assembleDebug        # Windows: gradlew.bat :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. Android Studio (Ladybug or newer) opens the project directly. Point Gradle at your SDK with `local.properties` (`sdk.dir=...`) or `ANDROID_HOME`.

### Project layout

```
app/src/main/java/app/murmur/
  core/vpn       VpnService, capture engine, TCP/UDP flows, quick tile, boot receiver
  core/net       packet parsing, DNS, TLS SNI / HTTP sniffing, connection owner lookup
  core/rules     firewall rules, domain patterns, lockdown
  core/threat    DigiInn360 Shield threat lists and index
  core/pcap      PCAP / PCAPNG writer
  core/stats     session statistics
  core/settings  preferences, DNS presets, export / import
  ui/            Jetpack Compose screens: board, apps, shield, stats, settings, onboarding
site/            static product site and privacy page (GitHub Pages)
store/           Google Play listing, declarations and launch checklist
docs/            banner and screenshots
```

`DESIGN.md` documents the departure-board design system and DigiInn360 brand rules; `PRODUCT.md` the product principles.

## Contributing

Bug reports, ideas and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first. To report a security vulnerability privately, follow [SECURITY.md](SECURITY.md) instead of opening a public issue.

## Credits

Murmur is an independent implementation by DigiInn360. It was inspired by the ideas behind open-source tools such as [PCAPdroid](https://github.com/emanuele-f/PCAPdroid) and NoRoot Firewall; it contains none of their code. Fonts: Barlow and Barlow Condensed (Jeremy Tribby) and JetBrains Mono, under the SIL Open Font License 1.1 (see [`licenses/`](licenses)). Threat lists belong to their publishers and are used under their own terms.

## License

Copyright 2026 DigiInn360.

The source code is licensed under the [Apache License 2.0](LICENSE). See [NOTICE](NOTICE).

The **DigiInn360 name, logo and mark are trademarks of DigiInn360** and are not covered by the Apache License. Forks are welcome, but please give your build its own name and icon and do not present it as an official DigiInn360 release.

## About DigiInn360

<a href="https://digiinn360.com"><img src="store/brand/digiinn360_logo_ink.png" alt="DigiInn360" height="48"></a>

**[DigiInn360](https://digiinn360.com)** is a PK-CERT empanelled cybersecurity company based in Islamabad, Pakistan, with over 100 engineers, analysts and specialists. *See risk from every angle.*

- **Services:** penetration testing and offensive security, governance, risk and compliance (GRC), network and infrastructure security, data and application security, managed SOC and security operations, secure software development and training.
- **Products:** ShadowAD, AppSiege, SysBastion, AeroNexus, Aegis-Shield, DarkIntel360, the Colosseum cyber range, and now Murmur.

[digiinn360.com](https://digiinn360.com) · [LinkedIn](https://www.linkedin.com/company/diginn-360/) · [business@digiinn360.com](mailto:business@digiinn360.com)

<p align="center"><sub>Murmur · Security engineered by <a href="https://digiinn360.com">DigiInn360</a></sub></p>
