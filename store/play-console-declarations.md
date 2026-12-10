# Play Console declarations for Murmur

How to answer every App content form, based on what the code does today. Policy wording changes
often: anything marked **[verify]** is from memory of Play policy and must be checked against the
live Policy Center / Console text on the day you submit. Answers assume the app ships as built:
no analytics, no crash reporting SDK, no ads, no accounts, all capture data stays on device.

If you add any SDK (Firebase, Crashlytics, Sentry, an ad network), most answers below change.

---

## 1. VpnService

**Policy (Device and Network Abuse > VpnService) [verify exact text]:** only apps whose core
functionality needs it may use VpnService. Permitted categories include device security
(firewall, anti-virus), network tools, parental control, app usage tracking and others. Apps must:
- document the VpnService use in the store listing (done: "How it works" paragraph in `listing.md`);
- show a prominent in-app disclosure and get consent before the VPN starts (done: onboarding step 4
  and `VpnDisclosureDialog`, shown before Android's own VPN dialog);
- not collect personal and sensitive user data without disclosure and consent; not redirect or
  manipulate traffic for monetization (e.g. ad injection, affiliate rewriting); not use the VPN to
  get around other Play policies.

**Console:** Policy > App content. Since 2024 Play has asked VpnService apps to complete a
**VPN service declaration** (also surfaced as part of the permissions/feature declarations) **[verify
where it appears in your Console]**. Answers:

| Question | Answer |
|---|---|
| Core functionality using VpnService | Device security / network monitoring and firewall: on-device, per-app firewall and network traffic monitor. |
| Does the app tunnel traffic to a remote server? | No. The VPN is local; packets are handled on the device and forwarded to their original destinations. DNS queries are forwarded to the user-selected resolver (default Cloudflare 1.1.1.1). |
| Is user data collected or shared via the VPN? | No. Connection metadata is shown and stored only on device. |
| Is traffic manipulated for monetization? | No. The only modification is refusing connections the user (or an enabled threat list) blocks. |
| Encryption to a tunnel endpoint | Not applicable: there is no remote tunnel endpoint. Say so explicitly; the "must encrypt data to the VPN endpoint" clause targets remote VPNs. **[verify]** |
| Video | Record a 30 to 60 s screen capture: onboarding disclosure > "I understand" > Android VPN dialog > board showing live connections > blocking an app. Upload unlisted to YouTube and paste the link. |

**Reviewer instructions** (Policy > App content > App access): "No login. Open Murmur, follow the
4 onboarding steps, tap I understand, then OK on Android's VPN dialog. Open any app to see
connections on the Board. Block an app from the Apps tab."

## 2. Foreground service (FOREGROUND_SERVICE_SPECIAL_USE)

Apps targeting Android 14+ must declare each foreground service type in **Policy > App content >
Foreground service permissions**, with a description and usually a video.

- Type declared in the manifest: `specialUse` on `MurmurVpnService`, subtype property:
  "On-device network monitor and firewall: keeps the local VPN running so traffic can be shown and filtered."
- Console description to paste:
  > Murmur's VpnService must run as a foreground service for as long as the user has monitoring
  > turned on, so that every app's traffic keeps flowing through the on-device firewall and the
  > user can see and stop it from the persistent notification. It starts only when the user taps
  > Start (or after boot if the user enabled "Start with the phone") and stops when the user taps Stop.
- User impact if deferred or interrupted: all filtering stops and blocked apps regain network access.
- Video: same recording as the VPN one, plus pulling down the notification shade to show the persistent notification and its Stop action.

**[verify] Alternative worth asking the engine owner about:** Android documents that a VpnService
which the user has set as always-on is exempt from some FGS restrictions, and the `systemExempted`
type is reserved for such cases. `specialUse` is the honest, simplest declaration for a user-started
local VPN; keep it unless review asks otherwise.

## 3. QUERY_ALL_PACKAGES (Permissions declaration form)

This is the item most likely to slow approval. Play allows it only when the core purpose needs
broad visibility of installed apps. **Allowed categories include device security / anti-malware
and some network tools [verify the current list].** Suggested answer:

> Core purpose: per-app firewall and network monitor. Every network packet arrives with only a
> Linux UID; Murmur must map each UID to its installed app to show which app made the connection
> and to let the user block that app. This includes apps without a launcher icon (background
> services, system components), which a narrower `<queries>` filter would miss, so blocks and
> attributions would be wrong. The package list is used only on device and never transmitted.

**Fastest-approval recommendation (for the firewall/apps owner):** consider removing
QUERY_ALL_PACKAGES and declaring instead
```xml
<queries>
    <intent><action android:name="android.intent.action.MAIN" /></intent>
</queries>
```
plus showing "Unknown app (uid N)" for anything not visible. This avoids the declaration entirely,
at the cost of some background-only packages showing as unknown. You can add QUERY_ALL_PACKAGES
in a later update once the app is live. Decide before the first upload: if the permission is in
any uploaded AAB, the form must be completed.

## 4. Data safety

Google's definitions: data processed only on the device is not "collected"; "collected" means
transmitted off the device to you or a third party. **[verify]**

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **No** | Connection metadata, app list and payload heads never leave the device. No analytics, crash reporting, ads or accounts. |
| Is all user data encrypted in transit? | Not asked when nothing is collected. | |
| Do you provide a way to request data deletion? | Not asked when nothing is collected. In-app "Clear connection log" exists anyway. | |

Things to be ready to explain if a reviewer asks (keep them true in the code):
- **DNS forwarding:** the user's own DNS queries are forwarded to their chosen resolver, which
  happens on any phone. Murmur adds nothing to them. This is the user's traffic in transit, not
  data collected by the developer. **[verify]** If Google disagrees, the fallback answer is
  "Shared: Web browsing history > App functionality, user-initiated", which is not a desired label;
  the privacy policy already states it plainly.
- **Threat list downloads (if the threat area fetches lists online):** plain GET requests for
  public files; no user data in the request. If any list provider receives an identifier or API
  key tied to a user, this answer changes.
- Settings export writes a file where the user chooses; that is user-initiated and contains no capture data.

## 5. Content rating (IARC questionnaire)

- Category: **Utility, Productivity, Communication or Other** (not Game, not Social).
- Violence, sexuality, language, controlled substances, gambling: **No** to all.
- Does the app let users interact or exchange content with other users? **No.**
- Does it share the user's current physical location with other users? **No.**
- Does it allow purchase of digital goods? **No** (unless monetisation is added).
- Unrestricted internet access (a web browser or search engine)? **No.** Murmur only displays
  domain names of connections; it does not browse.
Expected result: Everyone / PEGI 3 / USK 0 **[verify the generated rating]**.

## 6. Target audience and content

- Target age groups: **18 and over** only. Picking 13+ or anything under 13 pulls in the Families
  policy and extra review; a network firewall gains nothing from it.
- Could the app unintentionally appeal to children? **No.**
- Store presence: no.

## 7. Other App content items

| Item | Answer |
|---|---|
| Privacy policy | URL of the hosted `site/privacy.html` (must be public, not a PDF, not geo-blocked, and match the app name). |
| Ads | **No, my app does not contain ads.** |
| App access | All functionality available without special access; paste the reviewer instructions above. |
| Government apps | No. |
| Financial features | None. |
| Health | None. |
| News app | No. |
| Account deletion | Not applicable: no accounts. |
| Data safety | See section 4. |
| Advertising ID | **No.** The app does not use the Advertising ID (no ad/analytics SDKs; make sure no transitive dependency adds `com.google.android.gms.permission.AD_ID`; check the merged manifest). |
| Photo and video permissions / Health Connect / Location / SMS / Call log / Accessibility | Not used. Do not add them. |
| Exact alarms, full-screen intent | Not used. |

## 8. Permissions in the current manifest and their justification

| Permission | Needed for | Console form? |
|---|---|---|
| INTERNET, ACCESS_NETWORK_STATE | Forwarding traffic, detecting network changes | No |
| BIND_VPN_SERVICE (on the service) | VpnService | VPN declaration (section 1) |
| FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE | Keep the VPN running | Yes (section 2) |
| POST_NOTIFICATIONS | Persistent "listening" notification | No |
| RECEIVE_BOOT_COMPLETED | Optional "Start with the phone" | No |
| QUERY_ALL_PACKAGES | Attribute connections to apps | Yes (section 3), or remove |
