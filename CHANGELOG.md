# Changelog

All notable changes to System Info are documented here. The format is based
on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project
aims to follow [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed

- Signing moved fully out of the project: `app/build.gradle.kts` no longer
  configures any signing (plain release builds are unsigned), and signed
  APK/AAB builds run through `android/built_version.bat` +
  `android/signing.init.gradle` with an external `keystore.properties`.
  The signing certificate is unchanged (same release key as 2.0.0).
  `android/signing.init.gradle` is committed (it contains no secrets);
  `android/dist/` build outputs are git-ignored.

### Fixed

- Duplicate `release` signing-config error when the init script and an
  in-project signing block were both present (the in-project block is gone).
- `built_version.bat` project-name parsing producing `android-2.0.0.*` /
  garbage output names when run from the `android/` folder — now derived
  from `rootProject.name` (`system_info-2.0.0.apk/.aab` in `android/dist/`).

## [2.0.0] — 2026-12-19

First **native Android** release. The Flutter implementation has been
completely replaced by a dependency-free Kotlin app (single `Activity` plus
an installed-apps browser, framework APIs only), rebuilt around the same
core job — show all the system information — and then substantially expanded
and device-tested. Same application ID (`com.ni6hant.systeminfo`) and signing
certificate as the Flutter releases, so this installs as a normal update.

Release artifacts (built from this tree, signed with the release key;
local copies in `release/v2.0.0/`, intentionally not committed to git):

| Artifact | Size | SHA-256 |
|---|---|---|
| `system_info_v2.0.0.aab` (Play Store bundle) | 277,085 bytes | `CBD0E697825DE86576BC15E1A18087436F26FDDECA2106588F2DAA7859178A75` |
| `system_info_v2.0.0.apk` (signed APK, e.g. for testing/GitHub) | 233,200 bytes | `447D2C24CE43E9CAEE53FD1546D97E236DAFEFC3345F0CF15CEB5B12C024D5F6` |

Signing certificate SHA-256:
`2f0d80ce970b4d5a510a06c2f85ea06bd17277c7664607e32ea8f47a2746f099`.
APK verified with `apksigner` (versionCode 14 / versionName 2.0.0), AAB with
`jarsigner` (“jar verified”).

### Added

- **Native rewrite** — no Flutter, no third-party runtime dependencies;
  framework Views built in code, platform themes. Signed release APK ~0.22 MB.
- **Summary box** at the top (always visible): Android version, brand/model/
  name, RAM/swap/storage **capacity bars** (green/amber/blue fills with
  used-of-total numbers), physical resolution, refresh rate, HDR luminance,
  diagonal, battery health, architecture, cameras, gyro/proximity/
  accelerometer availability, SIM slots, cellular tech.
- **Collapsible sections** (collapsed by default) with Expand/Collapse
  top-bar icon buttons and a per-section **Copy** button. System Features
  also folds internally behind a count line.
- **Expanded coverage: 57 → 101 section fields.** Device: `MemAvailable`,
  swap, kernel version, build time/user, VM runtime, uptime. Display:
  display name, current/supported refresh rates, HDR support + max
  luminance, screen diagonal, OpenGL ES version. Battery: health,
  temperature, voltage, technology, plugged source. Network: link speed,
  Wi-Fi frequency, RSSI. CPU: model name, kernel architecture, BogoMIPS,
  per-core max frequencies.
- **Cellular section:** telephony features (permissionless) plus SIM
  slots/states, active subscriptions, operator, country ISO, phone type,
  data/voice radio technology (2G/3G/4G/5G), roaming and serving-cell
  band/EARFCN/NRARFCN/ARFCN. Radio fields sit behind an optional
  `READ_PHONE_STATE` grant button in the section.
- **Sensors section:** count + full inventory, human-readable names first.
- **Sensor Data (live):** per-sensor Start/Stop (off by default, ~5 Hz,
  auto-off after the configured run time), Start All/Stop All controls
  visible even when collapsed, on-count, human names with raw HAL names
  behind an `i` toggle, and a red `!` (tap for the reason) instead of
  failure toasts.
- **Installed Apps browser:** searchable list (system apps first, then
  A–Z) with per-app details and **Backup APK** to
  `Downloads/SystemInfoBackups`.
- **Settings:** five themes picked by colour swatches — System (default,
  follows dark/light), Dark, Black (AMOLED), Light, Sepia; re-check
  interval and sensor run time as minute/second text boxes (5 s–10 min and
  5 s–60 min; defaults 60 s / 300 s) with red battery warnings;
  keep-running-in-background with red warning + confirmation.
- **Refresh timer:** battery, network, cellular, uptime and Summary
  dynamics re-check on the configured interval.
- **Export:** everything on screen to Markdown, XML, Text, CSV or PDF in
  `Downloads/SystemInfoExports` from the ⋮ menu.
- **Label/value styling:** bold green labels vs plain values throughout.
- **Maintainer docs:** `AGENTS.md` (agent manual, with a rule that every
  major update updates the docs — and logs itself), `docs/ARCHITECTURE.md`
  (field-by-field sources), this changelog, and unit tests (23 JVM tests).

### Changed

- Display is now a top-level section (was nested inside Device); the
  `Name` field reads the user-set device name (`Settings.Global`).
- Battery is read as one snapshot and then refreshed by the timer (the
  Flutter app live-streamed state only and let the level go stale).
- Sensor inventory rows are human-readable first; raw names are one tap away.
- Versioning moved from `pubspec.yaml` to `android/app/build.gradle.kts`;
  this release is versionName `2.0.0`, versionCode `14`.

### Removed

- Flutter entirely (`lib/`, pubspec, platform template folders, plugins,
  platform channel). The CPU reader is now an internal function, no channel.
- Per-field explanation bottom sheets (deliberate bare-minimum trade-off).
- The temporary network “Debug Error” card (Flutter-era Play Store bug).
- Unused dependencies (`sensors_plus`, unreferenced `telephony_info_plus`
  import, `cupertino_icons`) and unused permissions (`CHANGE_NETWORK_STATE`,
  Flutter `PROCESS_TEXT` queries). `READ_PHONE_STATE` returned only as the
  Cellular section's optional, purpose-limited permission.

### Fixed

- **Granting a runtime permission closed the app** (`onUserLeaveHint` fired
  for the system dialog and finished the activity) — guarded, with
  exception-isolated refreshes.
- Top rows hidden behind the action bar under enforced edge-to-edge
  (targetSdk 35+) — content padded by status/action/nav bars.
- Subnet Mask/Broadcast `Unavailable` on modern Android (`dhcpInfo.netmask`
  is 0) — now derived from the `LinkProperties` prefix length.
- IPv6 showing only the link-local address — global addresses preferred.
- Settings-open crash (single-colour `GradientDrawable`) and status-bar
  icons white-on-white in the Light theme — both found by device testing.

### Upgrade & Play Store notes

- Same package `com.ni6hant.systeminfo` and signing key: installs as an
  update over the Flutter releases. Next Play upload must use
  versionCode **> 14**.
- No data migration: the Flutter app stored nothing; native settings are
  fresh defaults (System theme, keep-running off, 60 s re-check, 300 s
  sensor run time).
- Upload the **`.aab`** to Play Console (the signed `.apk` is for testing /
  GitHub Releases). Target SDK is 36, min SDK 24.
- **Declaration required:** `READ_PHONE_STATE` is a sensitive permission —
  file the Play Console Sensitive permissions declaration (core
  functionality: on-device SIM/radio status display; no identifiers are
  read). `NEARBY_WIFI_DEVICES` carries the `neverForLocation` flag.
  `QUERY_ALL_PACKAGES` is deliberately *not* declared, so the Installed
  Apps list follows Android package-visibility rules.
- `.aab` backup of other installed apps isn't possible (bundles are build
  artifacts); APK backup copies the base APK only for split apps.

## [1.0.0] — 2026-05-07 (Flutter era, superseded by 2.0.0)

The original Flutter release line (last synced state `1.0.0+13`).

### Added

- Single-screen system information: Device (Android `Build` data via
  `device_info_plus`, incl. RAM/disk formatting and the system-features
  list), Display (via `MediaQuery`), Battery (`battery_plus`, live state),
  Network (`connectivity_plus` + `network_info_plus` behind the location
  permission), and CPU (Kotlin platform channel reading `/proc` + `/sys`).
- Collapsible sections with a required plain-language **explanation**
  bottom sheet on every field — the app's original differentiator.
- Open-source, ad-free, offline positioning; Play Store and GitHub
  Releases distribution.

### Known issue at the time

- Wi-Fi details didn't populate in Play Store builds (worked locally);
  a temporary debug-error card surfaced the exception. Removed with the
  2.0.0 rewrite; the native network path was re-verified on device.
