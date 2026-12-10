# Murmur launch checklist (Google Play)

Ordered for the fastest path to production. **[verify]** marks policy details recalled from memory
that change often; confirm in Play Console / Help Center before relying on them.

## 0. Blockers to fix in code before the first upload

- [ ] **Target SDK.** Play requires new apps and updates to target an API level within one year of
      the latest Android release. Deadlines fall on 31 August each year: API 35 from Aug 2025, and
      **API 36 (Android 16) expected from Aug 2026 [verify]**. The project targets 35; today
      (Dec 2026) that is very likely too low for a new app. Bump `compileSdk`/`targetSdk` to 36 and
      retest edge-to-edge and foreground-service behaviour.
- [x] Replace placeholders: `MurmurLinks.SITE` / `PRIVACY_POLICY` in
      `core/settings/DnsPresets.kt`, the URL in `store/listing.md`, the developer name, contact
      email and dates in `store/privacy-policy.md` and `site/privacy.html`.
- [x] `applicationId = "com.digiinn360.murmur"` (DigiInn360's reverse domain). It must be unique
      on Play and can never change after upload; confirm DigiInn360 controls the domain.
- [ ] Play developer account name: **DigiInn360** (matches the in-app About and the site).
- [ ] Decide on QUERY_ALL_PACKAGES (see `play-console-declarations.md` section 3). Removing it is
      the single biggest review-speed win.
- [ ] Check the merged manifest (`app/build/intermediates/merged_manifests/release/...`) for
      permissions you didn't add (AD_ID, etc.).
- [ ] Confirm every listing claim matches the release build.
- [ ] `versionCode` increases with every upload.

## 1. Account

- [ ] Play developer account ($25 one-time). Personal accounts: identity verification, verified
      email and phone, and (since 2024) confirming access to a physical Android device via the
      Play Console app **[verify]**. Organisation accounts need a D-U-N-S number.
- [ ] **New personal accounts (created after 13 Nov 2023) must run a closed test with at least
      12 testers opted in for at least 14 consecutive days before they can apply for production
      access** (lowered from 20 testers in Dec 2024) **[verify current numbers]**. Organisation
      accounts are exempt. Start this as early as possible: it is the longest step.
- [ ] Set up a dedicated support email; it is published on the listing.

## 2. Signing and build

- [ ] Create an **upload key** (`keytool -genkeypair -v -keystore murmur-upload.jks -keyalg RSA
      -keysize 2048 -validity 10000 -alias upload`). Back it up in two places. Never commit it.
- [ ] Add a `signingConfigs.release` that reads the keystore path and passwords from
      `~/.gradle/gradle.properties` or environment variables, not from the repo.
- [ ] Enrol in **Play App Signing** (mandatory for new apps; Google holds the app signing key).
- [ ] Build an **Android App Bundle**: `./gradlew :app:bundleRelease` (AAB is required for new apps).
- [ ] R8 is on (`isMinifyEnabled = true`). Smoke-test the *release* build: VPN start/stop, blocking,
      PCAP export, settings export/import. Add keep rules if kotlinx.serialization or reflection breaks.
- [ ] Upload the mapping file (Console does this automatically from AAB with R8).

## 3. Testing

- [ ] **Internal testing** track first (up to 100 testers, available within minutes, no review
      wait for the 14-day rule). Use it for your own devices.
- [ ] **Closed testing** track with 12+ testers who accept the opt-in link and keep the app
      installed for 14 days. Friends, family, a small community. Ask them to actually use it:
      Google asks about tester engagement in the production-access form **[verify]**.
- [ ] Device matrix: Android 8 (minSdk 26), 10, 12, 13 (notification permission), 14 (FGS types),
      15, 16. Light and dark theme. Font scale 1.3. TalkBack pass on onboarding and Settings.
- [ ] Check with "Remove animations" on: onboarding board shows the final state instantly.
- [ ] Pre-launch report (runs automatically on testing tracks): fix crashes and accessibility
      warnings it lists.

## 4. App content forms (Policy > App content)

Answers are in `play-console-declarations.md`:
- [ ] Privacy policy URL (site hosted and public)
- [ ] App access (reviewer instructions)
- [ ] Ads: No
- [ ] Content rating questionnaire
- [ ] Target audience: 18+
- [ ] Data safety: no data collected or shared
- [ ] Foreground service declaration (specialUse) + video
- [ ] VPN service declaration + video **[verify location in Console]**
- [ ] Permissions declaration for QUERY_ALL_PACKAGES (if kept)
- [ ] Government / financial / health / news: none
- [ ] Advertising ID: No

## 5. Store listing

- [ ] Paste copy from `listing.md`.
- [ ] Icon 512 x 512, feature graphic 1024 x 500, 4+ phone screenshots from the real app.
- [ ] Category Tools, contact email, website.
- [ ] Countries: all, or start with a few; note that a VPN-based app may be restricted in some
      countries' stores **[verify]**.

## 6. Apply for production

- [ ] After 14 days with 12+ testers: Dashboard > Apply for production. Answer honestly about
      testing, feedback received and changes made.
- [ ] Review typically takes days, sometimes longer for VPN/sensitive-permission apps; first
      review of a new account is usually the slowest **[verify]**.
- [ ] Use a **staged rollout** (e.g. 20%) for the first production release.

## 7. Common rejection reasons for this kind of app and how Murmur avoids them

| Risk | Mitigation already in place |
|---|---|
| VPN disclosure missing or after the system dialog | Onboarding step 4 and `VpnDisclosureDialog` precede `VpnService.prepare()`. Make sure every Start path checks `vpnDisclosureAccepted`. |
| Listing doesn't mention VpnService | "How it works" paragraph. |
| Data safety mismatch | No SDKs that collect data; policy and form say the same thing. |
| Misleading claims | Copy lists only shipped features; no ratings, counts or "best". |
| Broken functionality in review | Reviewer instructions; no login. |
| Privacy policy unreachable or generic | App-specific policy on its own page. |
| FGS type without justification | specialUse description + video. |

## 8. After launch

- [ ] Reply to reviews from the Console (no incentivised reviews).
- [ ] Keep target SDK current every August.
- [ ] Re-check Data safety whenever a dependency is added.
