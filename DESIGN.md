# Murmur design system

Direction: **Departure board.** Every network connection is a departure leaving the phone. The app reads like a station's departure board at night: a deep navy ground, white condensed type, tabular figures, and status words in a fixed column. Material 3 governs all structure, navigation and controls. The world lends only four things: **type, palette, density, and one signature move.**

Mode: Operate. Scanability and native Android expectations come before expression.

## Vocabulary (use in UI copy where it helps a non-expert)

| Network concept | Board word |
|---|---|
| Connection | Departure (in headings/marketing only; lists say "connection") |
| Destination domain / IP | Destination |
| App that made it | Carrier (UI label: the app name, never the word "carrier") |
| Port / protocol | Platform (Pro mode only) |
| Blocked | **CANCELLED** |
| Threat list hit | **THREAT** |
| Active flow | **LIVE** |
| Closed flow | **DONE** |

## Palette (code: `ui/theme/Color.kt`)

Night board is the default look; the light scheme is the printed daytime timetable (ivory paper, navy ink). Theme follows the system unless the user picks one.

- Ground `#0B1424`, surfaces step up `#111D31` / `#18263D` / `#203150`, ink `#F2F4F7`, muted ink `#9AA8BD`, rules `#22324B`, platform-sign blue `#2B4C80` for selection and containers.
- **Signal colours carry one meaning each, everywhere:** go green = allowed / live; cancel red = blocked by the user's rules; threat amber = matched a threat list. Amber is reserved: never use it for warnings, highlights or decoration.
- Access via `MaterialTheme.colorScheme` roles and `MaterialTheme.signals` (`go`, `cancel`, `threat`, `onSignal`, `rule`, `inkMuted`). Never write raw hex in screens.
- Primary buttons are filled ink-on-ground (white on navy at night), not a brand colour.

## Type (code: `ui/theme/Type.kt`)

- **Barlow Condensed** (board voice): display, headline, title, destinations, figures, status tags. Tabular numbers (`tnum`) on every figure.
- **Barlow** (reading voice): body, labels, buttons.
- **JetBrains Mono** (data voice): IPs, ports, hex dumps, raw headers. Only real data, mostly in Pro mode.
- Use Material roles (`MaterialTheme.typography.*`) plus `BoardText.destination | figures | data | tag`. Never hand-pick sizes. sp only.
- Status tags are uppercase condensed bold (CANCELLED, THREAT, LIVE). Everything else is sentence case.

## Density

Board lists are dense: 64dp minimum rows, 16dp side gutter, hairline rule between rows inset to the text column. Settings and onboarding breathe more. Touch targets stay 48dp minimum.

## Shapes

Squarish signs: radii 2 / 4 / 6 / 10 / 16dp (`MurmurShapes`). No pill-shaped containers except Material chips.

## Signature move: split-flap

`FlipText` (in `ui/components/Board.kt`): when a value changes (a status turns CANCELLED, a byte count grows, a new row's destination arrives) the old text rolls up and out and the new one rolls in from below, clipped to its line, 220ms exponential ease-out. Use it for values that change live: statuses, counters, headline numbers. Do not use it for static labels or page titles. It turns into an instant swap when the user has removed animations (`reducedMotion()`).

## Shared components (`ui/components/`)

- `BoardRow(connection, onClick, pro)`: the one row for every list of connections.
- `BoardHeader()`: TIME / DESTINATION / STATUS column strip.
- `StatusTag(kind)`: status word, always text plus colour.
- `Format`: bytes, times, durations, country flag.
- `MotionTokens`: `EaseOut`, durations; press feedback 120ms.

## Motion

One authored moment per screen at most. Material motion for navigation (fade-through). Press feedback on press, not release. Honor Remove animations.

## Bans (craft floor)

No eyebrow/kicker labels above headings. No gradient text. No glass blur decoration. No same-size icon+heading+text card grids as page structure; no nested cards. No hero-metric template (big number + small label + supporting stats). No side-stripe borders on cards. No emoji as icons (country flags in data are data, fine). Monospace only for data. Never colour alone for state.

## Accessibility

48dp targets, TalkBack `contentDescription` on rows and icon buttons, contrast 4.5:1 body / 3:1 large, test at font scale 1.3 and in both themes.

## DigiInn360 branding (added)

Murmur is a DigiInn360 product. Brand colours sampled from the official logo: navy `#001733` (now the night-board ground) and red `#DB000A` (day) / `#FF4D57` (night lift). The brand red IS the cancel signal: a CANCELLED row is DigiInn360 protection acting, so brand and meaning agree. Never use brand red for decoration that is not protection.

- Assets: `res/drawable-nodpi/digiinn360_mark.png` (shield "d" mark), `digiinn360_logo_ink.png` (for light surfaces), `digiinn360_logo_white.png` (for navy). Same files in `site/assets/brand` and `store/brand`. Never recolour, stretch or crop the logo.
- Components (`ui/components/Brand.kt`): `DigiInnMark(size)`, `DigiInnLogo(height)` (auto ink/white), `MurmurLockup()` (mark + "Murmur" + "by DigiInn360"), `DigiInnSignature()` (footer: logo + "Security engineered by DigiInn360").
- Where the brand appears: launch splash (mark on navy), Board top bar (lockup), onboarding first step, Shield status panel, Settings About, foreground notification text, end of long screens (signature), website, store listing. Not on every row: the board stays a working tool.
- Applicaton id: `com.digiinn360.murmur`. Default theme: night board (dark); day timetable stays available.

## Split-flap tiles (added)

`SplitFlapDisplay(text)` in `ui/components/SplitFlap.kt`: Solari-style per-character tiles on `Brand.FlapFace` with a hinge line; changed characters fold over, staggered left to right. Reserve for 1–2 headline values per screen (clock, live counters, protection status). `FlipText` remains for in-row values.
