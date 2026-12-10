# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Stack

delegated: Kotlin + Jetpack Compose (Material 3), minSdk 26, targetSdk 35, single Gradle module. Chosen because the user asked for whatever gets through Google Play review fastest: first-party toolchain, no root, VpnService-based local capture, all processing on-device.

## Users

Two audiences in one app (confirmed: "both, with a pro mode"):
- Everyday privacy-minded Android users who want to see which apps talk to the internet, to whom, and block what they don't trust. Plain language, few knobs.
- Security / pentest professionals who want connection-level detail, filters, raw payload hex, and PCAP export for Wireshark. Reached through a Pro mode toggle, not a separate app.

## Product Purpose

Murmur listens to the quiet network chatter of every app on the phone, without root, and makes it legible: who is talking, to which domain and country, how much, and whether the destination is known-bad. It lets the user silence any app or domain with one tap. Success: a non-expert spots and blocks a tracker in under a minute; a pro exports a clean capture without a PC.

## Positioning

A firewall, traffic monitor and threat detector in one no-root app, processed fully on-device, where the default view speaks plain language and Pro mode reveals the packets. Inspired by the concepts of open-source tools such as PCAPdroid and NoRoot Firewall, implemented independently (no code reuse).

## Operating Context

- Runs as a local VPN (Android VpnService); only one VPN can be active at a time.
- Used in short glances (what just phoned home?) and long sessions (pro capture during a test).
- Google Play distribution: VpnService policy requires the VPN to be core functionality, a prominent disclosure before consent, and no off-device data collection.

## Capabilities and Constraints

Version 1 includes, per user: live connections log, per-app firewall, domain blocking, threat detection from public blocklists, traffic stats, PCAP export, plus additional features the build team proposes. No root features. No traffic decryption (TLS MITM) in v1. No analytics or telemetry SDKs. Undecided: monetisation, privacy-policy URL.

## Brand Commitments

Name: Murmur (chosen by Claude at the user's request; user may rename).

## Evidence on Hand

No users, reviews, press or benchmarks exist. Never fabricate them in store copy or UI.

## Product Principles

1. Plain first, packets on demand: every screen reads for a non-expert; Pro mode adds depth, never replaces clarity.
2. Nothing leaves the phone: no capture data, analytics or identifiers are sent anywhere.
3. One tap to silence: blocking is always one action from where the user notices a problem.
4. Honest signals: threat flags state their source list; never alarm without evidence.

## Accessibility & Inclusion

Material 3 baseline: 48dp touch targets, sp type that follows system font scale, TalkBack labels on every control, never colour alone for blocked/threat state.
