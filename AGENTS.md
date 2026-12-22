# AGENTS.md — Working on System Info

> **Read this first.** This file is the operating manual for any AI agent or
> developer picking up this codebase. It describes the **native Android**
> app (the Flutter implementation was removed on 2026-12-19 — see the
> major-update log in §12). If this file and the code disagree, trust the
> code and update this file.
>
> Deep reference (every displayed field, its framework source, permissions,
> build config): [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
> Human-facing description: [README.md](README.md)

---

## 1. Documentation rule — mandatory for every major update

**Every major update must update the Markdown docs in the same change.**
Concretely, a major update (anything user-visible or structural: fields
added/removed, permissions, architecture, dependencies, build/versioning,
package identity, known-issue status) is not done until **all three** are
updated and cross-checked against the code:

1. `AGENTS.md` (this file) — rules, contracts, traps, recipes, **and a new
   entry in the major-update log (§12)**.
2. `docs/ARCHITECTURE.md` — field inventory, data sources, build config.
3. `README.md` — product-facing behavior, permissions, build instructions,
   known issues.
4. `CHANGELOG.md` — on every release/version bump: dated entry with
   Added/Changed/Fixed/Removed, artifact hashes, and upgrade notes.

Small copy/typo fixes to docs themselves, and comment-only code tweaks, are
exempt. When in doubt, update the docs — stale docs are a bug here.

## 2. What this app is (30-second version)

**System Info** is a tiny, dependency-free, single-Activity **native
Android** app (Kotlin, framework Views only) that displays detailed
hardware/OS information about the device it runs on: device/build
identifiers, display metrics, battery, network/Wi-Fi details, and
CPU/kernel info, sensor and camera inventories, and an installed-apps
browser — 101 section fields plus a 19-field Summary box, in 9 collapsible
sections plus live sensor rows in the Sensor Data section. Top-bar icons
open Expand/Collapse/Settings; Export stays in the ⋮ overflow menu.

It exists because the author reviews devices (e.g. projectors) and found
manufacturers sometimes lie about specifications; the app shows the *actual*
values the OS reports (usable RAM/disk vs advertised, real resolution,
security patch date, …) simply and offline. Full story in [README.md](README.md).

## 3. Product principles — non-negotiable

1. **Open-source, ad-free, no payments, completely offline.** No backend, no
   analytics, crash reporting, ads, or network requests. (The `INTERNET`
   permission is retained only as a release-build safeguard for local
   interface enumeration — see §7.)
2. **Radically small and simple.** Zero third-party dependencies: plain
   `android.app.Activity`, platform theme, programmatic Views. Do not add
   libraries (AppCompat, Compose, plugins…) without a strong reason — APK
   size and bare-bones simplicity are the point of the native rewrite.
3. **Show the raw reported values**, one screen, no accounts, no settings.
4. **Minimal, justified permissions.** Runtime permissions exist only so
   Android reveals Wi-Fi SSID/BSSID: location, plus `NEARBY_WIFI_DEVICES`
   on Android 13+ as the alternative path.
   Any new permission needs a reason, a manifest entry, graceful denial
   handling, and a README note.
5. **Explanations were deliberately dropped in the native rewrite** (they
   were the Flutter app's differentiator; the rewrite trades them for the
   smallest possible app that still shows all the information). Restoring
   them is a product decision, not a drive-by change — see §12.

## 4. Repo map

| Path | What it is | Edit? |
|---|---|---|
| `android/app/src/main/java/com/ni6hant/systeminfo/MainActivity.kt` | **The entire app**: UI construction, all nine sections, native CPU reader (`getCpuInfo()`), formatting helpers. | Yes — main work happens here |
| `android/app/src/test/java/com/ni6hant/systeminfo/SystemInfoHelpersTest.kt` | JVM unit tests (19) for all pure helpers in §6. Run `gradlew testDebugUnitTest`. | Yes, when helpers change |
| `android/app/src/main/java/com/ni6hant/systeminfo/AppsActivity.kt` | Installed-apps browser: search + sorted list (system first) + per-app APK backup to Downloads. | Yes, apps-list work only |
| `android/app/src/main/res/values/themes.xml`, `res/drawable/ic_expand_all.xml`, `ic_collapse_all.xml` | Black (AMOLED) + Sepia themes; top-bar expand/collapse vector icons. | Rarely |
| `android/app/src/main/AndroidManifest.xml` | Permissions + the single launcher activity. Platform theme only. | Carefully (§7, §8) |
| `android/app/build.gradle.kts` | App module: versions, minify (no signing by design). **Version source of truth** (`versionCode`/`versionName` in `defaultConfig`). | Yes |
| `android/built_version.bat`, `android/signing.init.gradle` | Manual signed-release workflow: external `keystore.properties` injected via init script; outputs to `android/dist/` named from `rootProject.name` + version. | Rarely |
| `android/build.gradle.kts`, `android/settings.gradle.kts` | Plugin versions (AGP `8.11.1`, Kotlin `2.2.20`), repositories. | Rarely |
| `android/gradle/wrapper/`, `android/gradlew(.bat)` | Gradle `8.14` wrapper — **committed** (do not re-ignore. `android/.gitignore` was fixed for this in the rewrite). | No |
| `android/app/proguard-rules.pro` | Release rules file (intentionally near-empty; no reflection/JNI in app). | Rarely |
| `android/app/src/main/res/mipmap-*`, `res/values/colors.xml` | Launcher icons (adaptive icon: foreground PNGs + `#000000` background). **No generator config anymore** — regenerate via Android Studio's Image Asset tool if the icon changes. | Rarely |
| `assets/app_icon.png` | Source artwork the mipmaps were generated from. Not bundled in the APK. | Rarely |
| `AGENTS.md`, `docs/ARCHITECTURE.md`, `README.md`, `CHANGELOG.md` | The docs. Update with every major change (§1); changelog on every release. | Yes |
| `android/key.properties`, `*.jks`, `android/local.properties`, `**/build/`, `.gradle/`, `.kotlin/` | Signing secrets / local config / build output. Git-ignored. **Never commit, never print secrets.** (`key.properties` keys: `keyAlias`, `keyPassword`, `storeFile`, `storePassword`.) | No |

Removed in the rewrite (do not resurrect without a product decision):
`lib/`, `pubspec.*`, `.metadata`, `analysis_options.yaml`, `test/`,
`ios/ web/ linux/ macos/ windows/`, `.flutter-plugins-dependencies`, the
old Kotlin platform-channel `MainActivity`, Flutter launch themes/splash
drawables. JVM unit tests cover only the pure helpers; there are no
instrumented/on-device automated tests — verification is
`testDebugUnitTest` + builds + on-device (see §10, §11).

## 5. Architecture in one screen

```
MainActivity : Activity            (platform Theme.Material, label "System Info")
└── ScrollView
    └── LinearLayout (vertical, 16dp padding, built in onCreate)
        ├── "Device"   TextView header + "Label: value" rows   [Build.* snapshot]
        ├── "Display"  header + rows                           [DisplayMetrics]
        ├── "Battery"  header + rows                           [sticky intent, snapshot]
        ├── "Network"  header + rows                           [Connectivity/WifiManager]
        ├── "Cellular" header + rows                           [TelephonyManager (optional phone permission)]
        ├── "CPU"      header + rows                           [getCpuInfo(): /proc, /sys]
        ├── "Sensors"  header + rows                           [SensorManager list]
        ├── "Camera"   header + rows                           [CameraManager characteristics]
        └── "Installed Apps" rows                                [opens AppsActivity: search/list/backup]
```

Everything is read once at launch (display metrics follow configuration
changes via the normal Activity lifecycle). There is no refresh button, no
state class, no second screen, no persistence. Wi-Fi detail rows keep live
`TextView` references (`wifiFields` map) so they can be refreshed in place
when the location-permission result arrives.

## 6. UI building blocks (all in `MainActivity.kt`)

| Helper | Role |
|---|---|
| `addSection(container, title)` | Bold 18sp green-tinted header `TextView`. |
| `addField(container, label, value)` | Selectable `TextView` reading `Label: value` (14sp, wrapped). Returns the view. Selectable so specs can be copied out. |
| `addWifiField(container, key, label)` | `addField` + registers the view in `wifiFields` for later refresh. |
| `setWifiField(key, value)` / `setAllWifiFields(value)` | Rewrites a registered Wi-Fi row's `Label: value` text. |
| `dp(Int)` | dp → px via display density. |
| `formatBytes(Long)` | `120.0 GB` style (1024-based, B…TB, one decimal). RAM + disk. |
| `intToIp(Int)` | WifiManager little-endian int → dotted IPv4. |
| `String?.orUnavailable()` / `Array<String>?.orUnavailableJoined()` | Empty/null → `Unavailable` (arrays joined with `, `). |
| `dimenDp(name)` | Framework dimen (status/nav bar) by resource lookup → dp string, else `Unavailable`. |
| `densityBucket(dpi)` | mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi thresholds. |
| `isPhysicalDevice()` | Heuristic emulator check (see ARCHITECTURE.md). |
| `batteryStatusLabel` / `batteryHealthLabel` / `pluggedLabel` | Sticky-intent battery enums/bitmask → labels. Internal + unit-tested. |
| `parseMemInfo` / `cpuInfoValue` / `parseTotalCores` | `/proc/meminfo` and `/proc/cpuinfo` text parsers. Internal + unit-tested. |
| `netmaskFromPrefix` / `broadcastFromIpv4` | CIDR prefix → netmask/broadcast (LinkProperties fallback). Internal + unit-tested. |
| `formatRefreshRate(s)` / `formatUptime` / `glEsVersionString` | Display/GL/uptime formatting. Internal + unit-tested. |
| `cameraFacingLabel` / `sensorTypeLabel` | Camera lens facing / sensor type int → label. Internal + unit-tested. |
| `setSectionExpanded` / `setAllSectionsExpanded` | Toggle one/all section bodies (collapsed by default) + header arrow. |
| `collectBodyTexts` / `copySection` | Section copy: untagged TextViews under a body → clipboard + toast. |
| `networkTypeLabel` / `phoneTypeLabel` / `simStateLabel` | Telephony ints → labels (2G/3G/4G/5G, GSM/CDMA/SIP, SIM states). Internal + unit-tested. |
| `showSettings()` | Settings dialog: theme, refresh interval 1–10 min, keep-running. Persists to `settings` prefs. |
| `refreshDynamicValues()` + `refresh*Fields()` | Timer tick: battery, connection type, Wi-Fi, cellular, uptime, summary dynamics. |
| `exportAll(ExportFormat)` + builders | MD/XML/TXT/CSV/PDF export of current UI texts to `Downloads/SystemInfoExports`. |
| `themeResFor` / `escapeXml` / `csvCell` / `saveBytesToDownloads` | Theme resolution + export escaping/saving. Internal + unit-tested (pure ones). |
| `addCapacityBar` / `updateCapacityBar` / `capacityPercent` | Summary RAM (green) / Swap (amber) / Storage (blue) bars: used-of-total fill + numbers; percent helper unit-tested. |
| `humanSensorLabel` / `rawSensorLabel` / `renderSensorRow` | Sensor rows: human type name first (raw HAL name behind the `i` toggle). |
| `startAllSensors` / `stopAllSensorData` / `refreshSensorStatus` | Always-visible Sensor Data controls (Start All/Stop All + on-count); per-sensor auto-off uses `sensorRunSeconds`. |

## 7. Hard invariants & contracts

1. **Package identity is unchanged:** `applicationId` and `namespace` stay
   `com.ni6hant.systeminfo` (the Play Store id). Changing it breaks Play
   updates. Kotlin package is `com.ni6hant.systeminfo` and the source now
   lives in the matching folder `java/com/ni6hant/systeminfo/` (the old
   Flutter-era folder/package mismatch is gone).
2. **Versioning lives in `android/app/build.gradle.kts`**: currently
   `versionName` `2.0.0`, `versionCode` `14` (first native Play release;
   Flutter releases consumed ≤ 13). **Every later Play upload must exceed
   14.** Bump both fields there; nowhere else. Signed artifacts for upload
   are built with `android/built_version.bat` (external signing via
   `signing.init.gradle`) into `android/dist/`, then copied to the
   git-ignored `release/v<version>/` folder (hashes recorded in
   CHANGELOG.md).
3. **SDK pins:** `compileSdk`/`targetSdk` **36**, `minSdk` **24** (now pinned
   in-repo; was `flutter.minSdkVersion`), Java/Kotlin target **17**. `minSdk`
   24 is what the simple code assumes (e.g. `ConnectivityManager.activeNetwork`,
   runtime permissions, `Settings.Global.DEVICE_NAME` need no legacy branches).
4. **Zero dependencies.** Only the implicit Kotlin stdlib. No layout XML, no
   custom styles — platform `Theme.Material` in the manifest, UI built in
   code. Adding a dependency is a major update (docs + size justification).
5. **Permissions** (`AndroidManifest.xml`): `ACCESS_FINE_LOCATION` +
   `ACCESS_COARSE_LOCATION` (**dangerous**, runtime-requested — Android
   requires location for Wi-Fi SSID/BSSID); `NEARBY_WIFI_DEVICES`
   (**dangerous**, runtime-requested on API 33+ only, `neverForLocation`
   flag — the Android 13+ alternative path); `ACCESS_NETWORK_STATE`,
   `ACCESS_WIFI_STATE` (normal, auto-granted — connection type / Wi-Fi
   details); `INTERNET` (normal; retained release-build safeguard for local
   interface enumeration, **not** used for internet access);
   `READ_PHONE_STATE` (**dangerous**, declared but requested **only** from
   the Cellular section's grant button — SIM slots/state, operator, radio
   tech/band; see §7.8 exception). Removed vs the Flutter era:
   `CHANGE_NETWORK_STATE` (was a `connectivity_plus` internal), the telephony
   hardware feature, and the Flutter engine's `PROCESS_TEXT` queries block.
6. **Location flow:** if neither fine location (any version) nor
   `NEARBY_WIFI_DEVICES` (API 33+) is granted, `onCreate` requests
   fine+coarse (+ nearby on API 33+); Wi-Fi rows show
   `Location permission denied` until then;
   `onRequestPermissionsResult` calls `refreshWifiFields()`, which fills real
   values on grant (or `Location permission denied` on denial, or
   `Unavailable` when granted but SSID is unknown / not on Wi-Fi). There is
   no in-app re-ask button and no Settings deep-link — relaunch re-requests
   while not granted. Denial must never crash or leave blank rows.
7. **CPU reader contract (internal now, no platform channel):**
   `getCpuInfo(): Map<String,String>` with keys `availableCores`,
   `totalCores`, `governor`, `maxFrequency`, `minFrequency`, `hardware`,
   `features`, `modelName`, `kernelArchitecture`, `bogoMips` — same keys,
   sources, and formatting as the Flutter-era Kotlin
   code (see ARCHITECTURE.md §5.5). Per-field failures degrade to
   `"Unavailable"` (SELinux blocks many `/proc`/`/sys` paths on modern
   Android — that is normal, not a bug).
8. **Play-policy guardrails for new data.** Expansion fields must come from
   permissionless framework APIs (sensor enumeration, camera characteristics,
   battery intent extras, display modes, kernel files). Never add hardware
   identifiers (IMEI/MEID, serial, Android ID, advertising ID, device MAC),
   `QUERY_ALL_PACKAGES`, or `CAMERA`/`RECORD_AUDIO`/
   contacts-class permissions — the Sensors/Camera sections only *list*
   hardware and never open a sensor stream or camera. Anything
   permission-gated needs a Play declaration review = major update.
    One deliberate exception: `READ_PHONE_STATE` is declared and requested
    only from the Cellular section's grant button (request code 2) for
    SIM/radio details; identifier APIs are still never called, and the
    publisher must file a Play Console Sensitive permissions declaration.
9. **Edge-to-edge (targetSdk 35+).** `setDecorFitsSystemWindows(true)` is
   ignored on API 35+, so `onCreate` pads the ScrollView by status bar +
   action bar (top) and navigation bar (bottom) on API 35+ (classic opt-out
   kept for API 30–34). Verified on Android 16: without this the first rows
   hide behind the action bar. Do not remove the padding block.
10. **Settings, refresh timer & export.** Prefs (`settings`): `theme`
    (`system` default/`dark`/`black`/`light`/`sepia` — system follow is
    dark/light only), `keep_running` (default false; red warning text +
    confirmation dialog when newly enabled), `refresh_seconds`
    (default 60, clamped 5–600; legacy `refresh_minutes` migrated),
    `sensor_run_seconds` (default 300, clamped 5–3600). Refresh/sensor
    durations are minute+second text boxes; sub-minute refresh shows a red
    battery warning in the dialog. Theme applies via
    `setTheme(themeResFor(...))` before `setContentView`; status-bar icon
    appearance must be set **after** `setContentView` (`insetsController`
    is null before the decor view exists — crash seen on device). The timer
    re-reads only dynamic values (battery, connection type, Wi-Fi, cellular,
    uptime, Summary RAM/disk/health/refresh); everything else is a launch
    snapshot. Export reflects current on-screen texts (folded System
    Features/sensor rows export their current lines) to
    `Downloads/SystemInfoExports`.

## 8. Recipes for common changes

**Add a field to a section:** one `addField(body, "Label", <value>.orUnavailable())`
line in `addDeviceSection`, using the `Build.*` property; guard newer fields
by `Build.VERSION.SDK_INT` (e.g. `BASE_OS` needs 27) when `minSdk` requires it.
For sizes use `formatBytes(...)`; for `List<String>`/arrays use
`orUnavailableJoined()` or a `joinToString("\n")` multiline field.

**Add a field to a section:** same one-liner in that section's `addXSection`
function. For Wi-Fi details, register via `addWifiField` and populate it in
`refreshWifiFields()` (respect the permission-denied / unavailable fallbacks).

**Add a CPU field:** in `getCpuInfo()`, read the `/proc` or `/sys` source
inside its own try/catch with `"Unavailable"` default under the exact map
key; then one `addField` in `addCpuSection` reading `cpu["<key>"] ?: "Unavailable"`.
Verify on a real device — SELinux often blocks these paths.

**Add a top-level section:** write `addXSection(container)` (header + fields),
call it from `onCreate` in display order. Keep the snapshot-at-launch model.

**Add a permission:** justify in README/PR, declare in the manifest, request
at runtime with `requestPermissions`, handle denial with an in-UI message,
update ARCHITECTURE.md's permission table. Remember §1: docs in same change.

## 9. Known issues & traps (verified in current code)

1. **Network values are device/Android-dependent.** `WifiManager.connectionInfo`
   and `dhcpInfo` are deprecated (API 31+) and increasingly redacted:
   SSID/BSSID/IP can come back as `<unknown ssid>`, `02:00:00:…`, or zeros
   despite a grant (fine location, or `NEARBY_WIFI_DEVICES` on Android 13+),
   depending on Android version/OEM. The app
   maps those to `Unavailable`. The old Flutter app had a "network info
   missing on Play Store builds" bug with a temporary debug-error card; that
   code path and card were **removed with the rewrite**. **Do not declare the
   native network path fixed for release builds until verified on a
   release-signed build on a real device** (grant + deny flows, Wi-Fi and
   non-Wi-Fi states).
2. **Battery is a pure snapshot.** Level and state are read once from the
   sticky `ACTION_BATTERY_CHANGED` intent; nothing updates while the app sits
   open (the Flutter app live-updated state only). Standard for bare-minimum;
   relaunch to re-read.
3. **Location prompt appears on first launch** (whenever not yet granted);
   denial leaves the "Location permission denied" rows until relaunch.
4. **`Is Physical Device?` is a heuristic**, reimplemented from the old
   `device_info_plus` checks (fingerprint/model/hardware/product/manufacturer
   substrings). Short codes/names on future emulators or odd OEM ROMs can
   misclassify; treat the field as indicative.
5. **`Name` source changed** vs the plugin era: now the user-set device name
   (`Settings.Global.DEVICE_NAME`), not a Build field.
6. **Release signing is external:** `app/build.gradle.kts` configures no
   signing — plain `assembleRelease`/`bundleRelease` are unsigned (fresh
   clones build freely). Signed builds run `android/built_version.bat`,
   whose `signing.init.gradle` injects an external `keystore.properties`
   (arg/env `BIHARI_KEYSTORE_PROPERTIES`/default dir; `storeFile` relative
   to that file) into the release signing config. **Never commit key
   material.** Release uses minify + resource shrink with
   `proguard-rules.pro`. (If a stray in-project signing block reappears it
   collides with the init script's `release` config — duplicate-name error.)
7. **Test coverage is helper-only.** JVM unit tests cover the pure helpers
   (every pure helper in §6); the
   Flutter smoke test was deleted with Flutter and there are no instrumented
   tests. Verification = `testDebugUnitTest` + Gradle builds + on-device
   runs. Emulators differ (physical-device heuristic, Wi-Fi,
   `/proc/cpuinfo` content, location).
8. **Launcher icon has no generator config anymore.** Mipmaps in
   `res/mipmap-*` are the shipped artefacts; `assets/app_icon.png` is only
   the source artwork. Regenerate via Android Studio → Image Asset.
9. **Stale-artifact awareness:** `android/build/`, `android/app/build/`,
   `.gradle/`, `.kotlin/` and `android/local.properties` are local/machine
   files (git-ignored). Ignore/avoid editing generated outputs.
10. **Device-tested baseline (2026-12-19, Xiaomi/Android 16/API 36):**
    grant + deny permission flows, portrait/landscape, top/bottom layout,
    and the signed release install all pass. `Model Name` is `Unavailable`
    on ARM (x86-only `/proc/cpuinfo` field). Network redaction remains
    device-dependent (§9.1) even though subnet/broadcast now work via the
    LinkProperties prefix fallback.

## 10. Build, run, release

Prereqs: JDK 17+ and Android SDK platform 36 (SDK location via
`android/local.properties` `sdk.dir`, generated by Android Studio / `sdkmanager`).

```powershell
cd android
.\gradlew.bat testDebugUnitTest  # JVM tests for the pure helpers
.\gradlew.bat assembleDebug      # debug APK → app\build\outputs\apk\debug\
.\gradlew.bat assembleRelease    # release APK (unsigned; use built_version.bat for signed)
.\gradlew.bat bundleRelease      # release AAB for Play Store
```

Or open the `android/` folder in Android Studio and run the `app` configuration.

- Version source of truth: `versionCode`/`versionName` in
  `android/app/build.gradle.kts` (§7.2 — currently 2.0.0/14, next upload > 14).
- Distribution: [Play Store](https://play.google.com/store/apps/details?id=com.ni6hant.systeminfo)
  and [GitHub Releases](https://github.com/ni6hant/android-system-info-open-source-ad-free/releases)
  (repo: `github.com/ni6hant/android-system-info-open-source-ad-free`).

## 11. Agent verification checklist (before declaring a change done)

- [ ] `.\gradlew.bat testDebugUnitTest assembleDebug` succeed (and `assembleRelease` if build/signing touched)
- [ ] New/changed fields render on a **real Android device**, incl. Network grant **and** deny flows, Wi-Fi vs non-Wi-Fi
- [ ] No new dependencies/permissions without justification + docs (§1, §3, §7)
- [ ] Secrets untouched and uncommitted (`key.properties`, keystores); package id and version contract (§7) intact
- [ ] **`AGENTS.md` + `docs/ARCHITECTURE.md` + `README.md` updated in the same change**, including a §12 log entry for major updates (+ `CHANGELOG.md` on releases)

## 12. Major-update log

- **2026-12-19 — Native rewrite (Flutter removed).** The Flutter app
  (single-file Dart UI + plugins + Kotlin platform channel) was replaced by
  a dependency-free native Kotlin app: one `Activity`, programmatic Views,
  platform theme, no layout XML, no libraries. Same ~57 information fields
  (Device 32, Display 8 — now a top-level section instead of nested inside
  Device, Battery 2, Network 8, CPU 7), now read directly from framework
  APIs (`Build.*`, `DisplayMetrics`, sticky battery intent,
  `ConnectivityManager`/`WifiManager`, `/proc`+`/sys`). Deliberate
  bare-minimum trade-offs: per-field **explanations removed**, battery is a
  launch snapshot (no live stream), System Features is one multiline field
  (was collapsible list), dropped permissions `CHANGE_NETWORK_STATE` +
  `READ_PHONE_STATE`. Versioning moved from `pubspec.yaml` to
  `android/app/build.gradle.kts` (kept `1.0.0`/13; next Play upload needs
  14+). The mandatory docs rule (§1) was introduced with this update.
- **2026-12-19 — Unit tests for pure helpers.** `formatBytes`, `intToIp`,
  `densityBucket`, and the total-cores parsing were extracted to internal
  top-level functions and covered by JVM tests (JUnit 4, `testImplementation`
  only — still zero runtime dependencies, APK unchanged in kind). Follow-up
  fix in the same series: `getMemoryInfo` compile fix + `compilerOptions`
  DSL. Measured debug APK after the rewrite: ~0.99 MB.
- **2026-12-19 — Android 13+ Wi-Fi permission path.** Also request
  `NEARBY_WIFI_DEVICES` (`neverForLocation`) on API 33+ alongside location;
  either grant now unlocks the Wi-Fi detail rows (`wifiAccessGranted()`).
  Denied messaging unchanged.
- **2026-12-19 — Release verification.** `assembleRelease` (R8 + signing)
  succeeds; signed release APK measures ~0.19 MB (debug ~0.99 MB).
- **2026-12-19 — On-device expansion (+31 fields, 57 → 88; 5 → 7 sections).**
  Tested on a real Android 16 device via adb (grant/deny flows, rotation,
  release install). Fixes: edge-to-edge top clipping on API 35+ (§7.9),
  Subnet/Broadcast fallback via LinkProperties prefix (dhcp netmask is 0 on
  modern Android), global-over-link-local IPv6 preference. Additions, all
  permissionless/Play-safe (§7.8): Device `MemAvailable`/swap (meminfo),
  kernel version, build time/user, VM runtime, uptime; Display refresh
  rates, HDR support/luminance, diagonal, GL ES version; Battery health,
  temperature, voltage, technology, plugged; Network link speed/frequency/
  RSSI; CPU model name, kernel architecture, BogoMIPS, per-core max
  frequencies; new Sensors (count + full list) and Camera (count + per-camera
  facing/MP/focal/flash) sections. 19 JVM unit tests. Release APK ~0.20 MB.
- **2026-12-19 — Docs audit after the on-device expansion.** Corrected
  stale counts and references across all three MDs (88 fields / 7 sections,
  10 refreshable Wi-Fi rows, per-section field counts in ARCHITECTURE §5,
  CPU contract cross-reference now §5.5, test-helper inventory, network
  validation status). No code change in this entry.
- **2026-12-19 — Collapsible sections, Summary, Cellular (100 fields).**
  All sections now expand/collapse (collapsed by default, Expand/Collapse in
  the overflow menu) with per-section Copy buttons; System Features folds
  internally behind a count line. New always-visible Summary box (headline
  specs incl. SIM slots/cellular tech, best-effort). New Cellular section:
  permissionless telephony features plus SIM count/states, subscriptions,
  operator, phone/radio tech, roaming and serving-cell band behind an
  optional `READ_PHONE_STATE` grant button (device-verified: Dual SIM,
  2 active/Ready, operator, GSM/EDGE). §7.8 guardrail amended accordingly —
  publisher must file the Play Sensitive permissions declaration.
- **2026-12-19 — Live Sensor Data + close-on-leave.** New Sensor Data
  section: per-sensor Start/Stop (off by default, ~5 Hz values, auto-off
  after 5 minutes, failure toast e.g. wakeup pedometer). Leaving the app
  (Back/Home) stops all sensors and finishes the Activity unless the
  keep-running-in-background setting is on (Settings lands next; the
  preference and lifecycle hooks are already wired). Device-verified:
  accelerometer streaming + Stop, Back → launcher.
- **2026-12-19 — Installed Apps + APK backup.** New `AppsActivity`:
  searchable list sorted system-apps-first then A–Z, tap for
  package/version/type and **Backup APK** (base APK to
  `Downloads/SystemInfoBackups` via MediaStore; split apps noted as
  base-only). No `QUERY_ALL_PACKAGES` (Play-restricted) — the list follows
  Android package visibility (97 apps on the test device). `.aab` backup
  is not possible from an installed app. Device-verified search + backup.
- **2026-12-19 — Settings, refresh timer & export.** Overflow menu gains
  Settings (theme system/dark/light with status-bar icon fix, keep-running,
  refresh interval 1–10 min — all persisted) and Export as… (MD/XML/TXT/CSV/
  PDF to `Downloads/SystemInfoExports`, verified on device). Dynamic values
  (battery, network, cellular, uptime, Summary RAM/disk/health/refresh)
  re-check on the timer (device-verified 60 s tick). One crash found by
  device testing and fixed: `insetsController` before decor view existed.
- **2026-12-19 — Summary capacity bars.** Summary RAM/Swap/Storage are now
  coloured progress bars (used-of-total fill on a grey track) with the
  numbers retained (`X used of Y (Z% used · W free)`); Device section keeps
  the exact text fields. Bars refresh with the settings timer;
  `capacityPercent` is unit-tested.
- **2026-12-19 — Battery warning on keep-running.** The Settings dialog
  shows a warning under the keep-running checkbox, and turning it on
  requires confirming a battery-usage warning dialog before saving.
- **2026-12-19 — Permission-grant close bug + label/value styling.**
  Granting a runtime permission closed the app: `onUserLeaveHint` fired for
  the system permission dialog and finished the Activity. Fixed with a
  `permissionRequestInFlight` guard (set before every `requestPermissions`,
  cleared in the result), plus exception-isolated Wi-Fi/dynamic refreshes.
  Field labels are now bold+green vs plain values (`formatLabelValue`),
  applied in `addField` and every dynamic setter.
- **2026-12-19 — Top-bar icons, five themes, text-box settings, sensor-data overhaul.**
  Expand/Collapse/Settings are now visible top-bar icon buttons (Export
  stays in ⋮). Themes: System (default, dark/light follow), Dark, Black
  (AMOLED, `res/values/themes.xml`), Light, Sepia — picked by coloured
  swatches in Settings. Re-check and sensor run-time are minute/second
  text boxes (`refresh_seconds` 5–600 default 60 with red sub-minute
  warning; `sensor_run_seconds` 5–3600 default 300 with battery warning);
  keep-running warning is now red with a “can and will drain” confirmation.
  Sensor Data: Start All/Stop All + on-count visible even when collapsed,
  human-readable names first (raw HAL name behind `i`), failed starts show
  a red `!` (tap for reason) instead of a toast. Device-verified: Sepia +
  Black themes, 20 s refresh warning, Start All (34 on) auto-off back to
  0 at the configured 15 s run time, `!` dialog, `i` raw-name toggle. (One
  crash found on open and fixed: single-colour `GradientDrawable` needs
  ≥2 colours.)
- **2026-12-19 — Release 2.0.0 (versionCode 14).** First native Play
  release: bumped `versionName`/`versionCode` in `build.gradle.kts`, built
  signed APK + AAB (`assembleRelease bundleRelease`, signature/hash
  verification recorded in CHANGELOG.md), copied artifacts to the
  git-ignored `release/v2.0.0/` folder. Added `CHANGELOG.md` (2.0.0 +
  historical 1.0.0 entries) to the docs rule (§1 item 4).
- **2026-12-22 — External signing workflow.** In-project signing removed
  from `app/build.gradle.kts` (it collided with the init script's `release`
  config and pointed at the deleted in-project keystore). Signed builds now
  run `android/built_version.bat` + `signing.init.gradle` against an
  external `keystore.properties`; plain release builds are unsigned by
  design. Bat fixes: project name from `rootProject.name` (was producing
  garbage `android-2.0.0.*` names from the `android/` folder); init script
  validates required property keys. Device/build-verified: bat produces
  signed `dist/system_info-2.0.0.apk/.aab` identical (hash + cert) to the
  shipped 2.0.0 artifacts, and plain unsigned `assembleRelease` succeeds.
  `signing.init.gradle` un-ignored in `.gitignore` so it can be committed;
  `android/dist/` ignored. Local `android/key.properties` deleted (external
  copy is the source now).
