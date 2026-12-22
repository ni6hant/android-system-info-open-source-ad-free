# System Info — Android System Information

**Open-source, ad-free, no payments, and completely offline.**

System Info shows the real specifications of the Android device you are
holding — over a hundred values plus live sensor readings in one simple screen. No ads, no
paywalls, no nagging popups, no privacy-invasive permissions, no account,
no tracking. Just open it and know your device.

> **Native rewrite (2026-12-19):** the app was rebuilt from Flutter into a
> tiny native Android app — a single Kotlin `Activity`, framework APIs only,
> zero third-party dependencies. It shows the same system information as
> before — expanded after on-device testing to 101 fields in 9 sections
> plus an always-visible Summary box (sensors, cameras and an installed-apps
> browser included). The
> one deliberate trade-off for being as
> small as possible: the
> old per-field explanation popups are gone. Everything else — offline,
> ad-free, honest raw values — is unchanged.

## Why this app exists

Every new device I get, I need to go through all its data — especially when
it's a product I review, because I keep finding
[manufacturers lying about the specifications of the device](https://ni6hant.com/projectors/hy/300-pro-plus/).

So I built something I can download from the Play Store that isn't full of
crap (full-screen ads, payment screens, annoying nagging, privacy-risk
permission grabs, and just *not being simple*).

That goal shapes the details you will notice:

- **Advertised vs actual.** Devices showing ~7 GB of usable RAM out of an
  advertised 8 GB, or less usable storage than the box says, aren't lying by
  much — the app shows the actual usable sizes Android reports.
- **Raw values, plainly labelled.** Build fingerprints, codenames, CPU
  governors and the like, exactly as the OS reports them.

## Download & install

- **Play Store:** [com.ni6hant.systeminfo](https://play.google.com/store/apps/details?id=com.ni6hant.systeminfo)
- **GitHub Releases:** [releases tab](https://github.com/ni6hant/android-system-info-open-source-ad-free/releases)

## What it shows

One scrollable screen. A **Summary** box at the top always shows the
headline specs; the nine sections below it start collapsed — tap a
section title (or use the expand/collapse icons in the top bar) to open
it, and each section has a **Copy** button. The top bar also has a
**Settings** icon button (five themes picked by colour swatches — System,
Dark, Black AMOLED, Light, Sepia; keep-running-in-background with a red
battery warning and confirmation, because this can and will drain your
battery; re-check interval and sensor run time as minute/second text
boxes, with red warnings when they get battery-hungry) and the ⋮ menu
keeps **Export as…** (Markdown, XML,
Text, CSV or PDF of everything on screen, saved to
`Downloads/SystemInfoExports`). In the Summary, RAM (green), Swap (amber)
and Storage (blue) are shown as capacity bars — filled = used, with the
numbers right above them. Battery, network, cellular, uptime and the
Summary's bars/health/refresh values update on that timer; everything
else is read when the app opens:

| Section | What's inside |
|---|---|
| **Device** | Android version & API level, brand/model/manufacturer, board, bootloader, fingerprint, build ID/tags/type, supported CPU architectures (ABIs), low-RAM & physical-device flags, RAM/disk/swap sizes (actual usable sizes, incl. `MemAvailable`), kernel version, build time & user, VM runtime, uptime, security patch date, all system features |
| **Display** | Logical resolution (dp), physical resolution (px), pixel ratio & density bucket, status-bar and bottom-inset sizes, orientation, your text-scale setting, display name, current & supported refresh rates, HDR support and peak luminance, screen diagonal, OpenGL ES version |
| **Battery** | Charge level (%), charging state, health, temperature, voltage, battery technology, plugged source (AC/USB/wireless) — read when the app opens |
| **Network** | Connection type (Wi-Fi/mobile/VPN…), Wi-Fi name (SSID), BSSID, IPv4/IPv6 addresses, gateway, subnet mask, broadcast address, link speed, Wi-Fi frequency, signal strength (RSSI) |
| **Cellular** | SIM slots & states (single/dual SIM), active subscriptions, network operator, phone type, current data/voice radio technology (2G/3G/4G/5G), roaming, serving-cell band/frequency — the radio fields ask for an optional *Phone* permission via a button in the section; without it they show *Phone permission denied* |
| **CPU** | Available vs total cores, min/max frequency (overall and per-core), CPU governor, hardware platform, supported CPU features, kernel architecture, BogoMIPS — read directly from the Linux kernel (`/proc`, `/sys`). Some of these are blocked by Android on many devices and will show *Unavailable* |
| **Sensors** | How many sensors the device has, and every one of them by name, vendor and type (accelerometer, gyroscope, light, proximity, pedometer…) |
| **Sensor Data (live)** | Human-readable sensor names first (tap **i** for the raw hardware name). Optional per-sensor **Start** buttons — plus **Start All / Stop All** controls that stay visible even when the section is collapsed — stream live readings (accelerometer, gyroscope, proximity, light and every other sensor) and switch off automatically after the run time set in Settings (5 minutes by default). Sensors that can't start show a red **!** instead of a popup — tap it to see why. Leaving the app closes it completely (unless you turn on *keep running in background* in Settings) |
| **Camera** | How many cameras, and for each: facing (back/front), megapixels, focal length, flash availability |
| **Installed Apps** | Opens a searchable list of installed apps (system apps first, then A–Z; Android's package-visibility rules apply). Tap any app to **back up its APK** to Downloads — bundle (.aab) backup isn't possible from an installed app |

Values are long-press selectable, so you can copy specs straight out of the app.

## Privacy & permissions

The app makes **no network requests** and sends your data nowhere. It is
open-source (this repo), ad-free, and has no analytics or tracking.

Android only gates *some* of this data behind permissions, so the manifest
asks for a small, specific set:

- **Location (fine + coarse)** — the one runtime prompt you will see. Not
  because the app wants your location: Android requires it before it will
  reveal the name (SSID) and hardware address (BSSID) of the Wi-Fi network
  you're connected to. Decline it and the Wi-Fi rows simply say
  *Location permission denied*; grant it and they fill in immediately.
  On Android 13+, the system may instead ask for the *Nearby Wi-Fi devices*
  permission — flagged so the system knows it is never used to derive your
  location. Either grant unlocks the same Wi-Fi rows.
- **Network state / Wi-Fi state** — normal (auto-granted) permissions needed
  to read connection type and Wi-Fi details.
- **Internet** — declared so Android lets the app enumerate your local
  network interfaces in release builds. The app never accesses the internet.
- **Phone permission (optional, Cellular section only)** — tap *Grant phone
  permission for radio details* in the Cellular section if you want SIM
  slot/state, operator and current radio/band info. It is never requested
  at launch, and the app never reads IMEI, serial, your phone number, or
  Android ID with it.
- **Sensor & camera listings need no permission at all.** The app lists the
  device's sensors and camera *characteristics* (facing, megapixels, focal
  length) without ever opening a sensor stream or the camera itself, so no
  `CAMERA` permission is requested. Likewise, no phone-state, contacts, or
  package-list permissions are used, and the app never reads hardware
  identifiers (IMEI, serial, Android ID, advertising ID).

## Building from source

You need JDK 17+ and the Android SDK (platform 36). No Flutter required.

```powershell
cd android
.\gradlew.bat testDebugUnitTest # unit tests for the formatting helpers
.\gradlew.bat assembleDebug     # debug APK: app\build\outputs\apk\debug\
.\gradlew.bat assembleRelease   # release APK
.\gradlew.bat bundleRelease     # release AAB for the Play Store
```

Or open the `android/` folder in Android Studio and run the `app` configuration.

Notes:

- The entire app is one file:
  `android/app/src/main/java/com/ni6hant/systeminfo/MainActivity.kt`.
- Release signing is **external**: no key material lives in this repo and
  plain `assembleRelease` builds are unsigned. To build signed artifacts,
  run `android\built_version.bat` — it signs via `android\signing.init.gradle`
  using a `keystore.properties` kept outside the repo (path argument,
  `BIHARI_KEYSTORE_PROPERTIES` env var, or the script's default folder) and
  copies `system_info-<version>.apk/.aab` to `android\dist\`. Debug builds
  always work. See `AGENTS.md` §9.6/§10.
- App version lives in `android/app/build.gradle.kts`
  (`versionName "2.0.0"`, `versionCode 14`).

## Known issues

- **Some network values depend on your Android version.** On newer Android
  versions the system increasingly withholds Wi-Fi name/address details, so
  those rows may show *Unavailable* even after granting location. The
  previous Flutter app had a separate "network info missing on Play Store
  builds" bug (with a temporary debug-error card); that code was removed
  with the native rewrite. The native network path was verified on a real
  Android 16 device during development (grant and deny flows, signed
  release build), but the specific values shown remain device- and
  Android-version-dependent.
- **CPU details often show *Unavailable*.** Android blocks apps from reading
  parts of `/proc` and `/sys` on modern devices; that's the OS saying no,
  not an app bug.
- **Battery readings are from when the app opened** — then refreshed on the
  Settings timer (1 minute by default). Reopen the app to re-read everything else.
- **Exports reflect what's on screen.** Folded sections still export fully,
  but a folded System Features row and switched-off sensors export their
  current folded/off lines.

## For developers / agents

- **[AGENTS.md](AGENTS.md)** — how this app works, its invariants, recipes
  for common changes, known traps, the build/release notes, and the
  major-update log. Start there. It also contains a **mandatory rule: every
  major update must update these Markdown docs in the same change.**
- **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** — field-by-field
  inventory of everything shown, where each value comes from (framework API
  or kernel file), permissions, and build configuration.
- **[CHANGELOG.md](CHANGELOG.md)** — release-by-release changes, including
  the current 2.0.0 release artifacts and Play Store upgrade notes.
