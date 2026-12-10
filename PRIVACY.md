# Murmur privacy policy

Effective date: 10 December 2026
Developer: DigiInn360 (Murmur by DigiInn360), contact: business@digiinn360.com

This policy covers the Murmur app for Android. The same text is published at
https://digiinn360.github.io/MurMur---NoRoot-Firewall/privacy.html and in
[PRIVACY.md](https://github.com/DigiInn360/MurMur---NoRoot-Firewall/blob/main/PRIVACY.md).

## The short version

Murmur watches your phone's network traffic so it can show it to you and block what you choose.
All of that happens on your phone. We do not receive, collect, sell or share your traffic, your
connection history or any personal data. Murmur has no accounts, no analytics, no advertising and
no servers that your data is sent to.

## How Murmur uses Android's VPN

Murmur uses Android's VpnService to create a local VPN on your device. Your apps' network traffic
passes through this local VPN so Murmur can:

- show each connection: which app made it, the destination, and how much data moved;
- block connections from apps or to domains you choose, and to destinations on threat lists you enable;
- record traffic to a capture file, only when you start a recording in Pro mode.

The VPN does not send your traffic to the developer or to any third-party VPN server. Your apps'
traffic continues to the same destinations it would reach without Murmur.

You are asked to confirm this explanation in the app before Android shows its own VPN permission
dialog. You can stop the VPN at any time from Murmur's notification or the Quick Settings tile.

## What Murmur stores on your device

- Connection details: app name and package, destination domain and IP address, port, protocol,
  times, and amounts of data.
- In Pro mode: the first bytes (up to 512) of outgoing data of a connection, and capture files you
  choose to record.
- Your block rules and your settings.

This information is stored only in Murmur's private storage on your device. It is not included in
Android cloud backups. You can delete the connection log at any time in Settings > Clear connection
log, and uninstalling Murmur deletes everything Murmur stored.

Murmur does not decrypt encrypted (HTTPS/TLS) traffic and cannot read its contents.

## What leaves your device

Only what your apps were already sending, plus:

- **DNS lookups.** While the VPN is on, DNS queries from your apps are forwarded to the DNS server
  selected in Settings (Cloudflare 1.1.1.1 by default; you can choose Quad9, Google, AdGuard or your
  own). That provider's privacy policy applies to those lookups, exactly as it would to any phone
  using that DNS server.
- **Threat list updates.** If threat detection downloads public blocklists, Murmur requests those
  files from their publishers. These requests contain no information about your traffic or you
  beyond what any internet request reveals (your IP address).
- **Files you export.** When you share a capture or export settings, the file goes where you send
  it. Murmur never sends files on its own.

## Permissions

- VPN (BIND_VPN_SERVICE): to create the local VPN described above.
- Notifications: to show the required notification while Murmur is listening.
- Run at startup: only if you turn on "Start with the phone".
- Visibility of installed apps: to show which app made each connection and to let you block apps.
  The list never leaves your device.
- Foreground service: to keep the local VPN running while monitoring is on.

## Children

Murmur is not directed at children and does not knowingly collect any data from anyone.

## Changes

If this policy changes, the new version will be published at the same address with a new effective
date. If a change would ever involve data leaving your device, the app will ask for your consent first.

## Open source

Murmur's full source code is public under the Apache License 2.0, so anyone can check that it
behaves as described here: https://github.com/DigiInn360/MurMur---NoRoot-Firewall

## Contact

Questions: business@digiinn360.com

DigiInn360, Office 3, TwinHub, Interlace Plaza, I-8 Markaz, Islamabad, Pakistan · https://digiinn360.com
