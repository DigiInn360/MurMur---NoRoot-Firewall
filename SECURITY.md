# Security policy

Murmur is built by [DigiInn360](https://digiinn360.com), a cybersecurity company, and we take
reports about it seriously.

## Reporting a vulnerability

Please **do not open a public issue** for a security problem. Instead:

- use GitHub's **[Report a vulnerability](https://github.com/DigiInn360/MurMur---NoRoot-Firewall/security/advisories/new)**
  form (private security advisory), or
- email **business@digiinn360.com** with the subject `Murmur security`.

Include the Murmur version (Settings → About), your Android version and device, and steps to
reproduce. We will acknowledge your report within 5 working days, keep you updated, and credit
you in the release notes if you wish.

## Scope

In scope: anything that makes Murmur leak traffic or data off the device, bypass a block rule
or the DigiInn360 Shield without the user's choice, expose its stored data to other apps, or
crash in a way an attacker can trigger remotely.

Out of scope: limits that Android's VpnService imposes on every no-root firewall (for example
traffic of apps excluded by the system, or another VPN taking over), and issues in third-party
threat lists themselves.

## Supported versions

Security fixes go into the latest release.
