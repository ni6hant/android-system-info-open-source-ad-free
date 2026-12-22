# Architecture — System Info (native Android)

> Technical reference for **System Info**, an open-source, ad-free, offline
> **native Android** app (Kotlin, framework Views, zero dependencies) that
> shows the true hardware/OS specs of the device it runs on.
> Agent operating rules, known traps, and the mandatory docs-update rule
> live in [../AGENTS.md](../AGENTS.md); the product story is in
> [../README.md](../README.md). The Flutter implementation was removed on
> 2026-12-19 (see AGENTS.md §12); §9 summarizes the migration deltas.

## 1. Runtime shape

One Activity, one scrollable column, launch-time snapshot data.

```
MainActivity : Activity   (manifest theme @android:style/Theme.Material, label "System Info")
└── ScrollView
    └── LinearLayout (vertical, 16dp padding)       built in onCreate()
    ├── Summary box (always visible, 19 headline fields, not collapsible;
    │   RAM/Swap/Storage shown as capacity bars)
    └── 8 collapsible sections (collapsed by default; header tap toggles,
        overflow menu Expand/Collapse All, per-section Copy button)
        ├── TextView "Device"  + 40 field rows
        ├── TextView "Display" + 15 field rows      (top-level since the rewrite)
        ├── TextView "Battery" + 7 field rows
        ├── TextView "Network" + 11 field rows      (10 Wi-Fi rows refreshable, §4)
        ├── TextView "Cellular" + 12 field rows     (10 phone-gated, §5.8)
        ├── TextView "CPU"     + 11 field rows
        ├── TextView "Sensors" + 2 field rows       (count + full list)
        ├── "Sensor Data" rows (live, device-dependent count)
        ├── TextView "Camera"  + 2 field rows       (count + per-camera lines)
        └── "Installed Apps"   + 1 row              (opens AppsActivity)
```

`onCreate` builds the UI, populates all sections synchronously from
framework APIs, then — if fine location is not granted — fires the runtime
permission request. `onRequestPermissionsResult` re-runs the Wi-Fi field
population in place. No other lifecycle work; display values naturally
follow configuration changes (rotation, font scale) on recreation.

## 2. UI construction helpers

| Helper | Behavior |
|---|---|
| `addSection(container, title)` | Header `TextView`: bold 18sp, green (`#81C784`), padding 24dp top / 8dp bottom. |
| `addField(container, label, value)` | Row `TextView`: `"Label: value"`, 14sp, wraps, selectable (long-press copy), 6dp bottom padding. |
| `addWifiField(container, key, label)` | Row registered in `wifiFields[key] = label to view` for permission refresh. |
| `setWifiField(key, value)` | Rewrites one registered row as `Label: value`. |
| `setAllWifiFields(value)` | Rewrites all ten Wi-Fi detail rows (denied/unavailable states). |
| `dp(Int)` | dp → px via `displayMetrics.density`. |

No XML layouts, no custom styles/drawables beyond launcher mipmaps.

**Edge-to-edge handling (`onCreate`):** on API 35+ (where
`setDecorFitsSystemWindows(true)` is ignored) the `ScrollView` is padded by
framework `status_bar_height` dimen + theme `actionBarSize` (top) and
`navigation_bar_height` dimen (bottom), so content starts below the bars;
on API 30–34 the classic `setDecorFitsSystemWindows(true)` opt-out is used;
below 30 the default already fits. Without this the first rows hide behind
the action bar (device-verified on Android 16).

## 3. Formatting helpers

| Helper | Semantics |
|---|---|
| `formatBytes(Long)` | ≤0 → `0 B`; else repeatedly ÷1024 → one-decimal `B/KB/MB/GB/TB` via `Locale.US` (e.g. `120.0 GB`). Used for RAM (bytes from `MemoryInfo`) and disk (`StatFs`). Internal + unit-tested. |
| `intToIp(Int)` | Dotted IPv4 from a WifiManager int (little-endian: low byte is first octet). Internal + unit-tested. |
| `String?.orUnavailable()` | null/empty → `Unavailable`. Applied to `Build.*` strings, device name, SSID/BSSID. |
| `Array<String>?.orUnavailableJoined()` | null/empty → `Unavailable`; else `joinToString(", ")`. Used for ABI lists. |
| `dimenDp(name)` | Framework dimen by `getIdentifier(name,"dimen","android")` → `N dp` (px÷density, rounded); missing → `Unavailable`. |
| `batteryStatusLabel` / `batteryHealthLabel` / `pluggedLabel` | Sticky-intent status/health enums and plugged bitmask (AC/USB/Wireless/Dock) → labels. Internal, unit-tested. |
| `formatUptime(Long)` | ms → `01:01:01` or `1d 01:01:01`; negatives clamp to 0. Internal, unit-tested. |
| `glEsVersionString(Int)` | Packed ES version int → `3.2`; 0 → `Unavailable`. Internal, unit-tested. |
| `parseMemInfo(String)` / `cpuInfoValue(String,String)` | `/proc/meminfo` → key→kB map; first `/proc/cpuinfo` line with prefix → after-colon text. Internal, unit-tested. |
| `netmaskFromPrefix(Int)` / `broadcastFromIpv4(String,Int)` | CIDR prefix → dotted netmask / broadcast address; invalid → `Unavailable`. Internal, unit-tested. |
| `formatRefreshRate(Float)` / `formatRefreshRates(FloatArray)` | `120.00001f` → `120 Hz` (0.1 Hz precision, deduped/sorted). Internal, unit-tested. |
| `cameraFacingLabel(Int)` / `sensorTypeLabel(Int)` | Lens-facing / sensor-type ints → labels (`type N` fallback). Internal, unit-tested. |
| `formatLabelValue(label, value)` | Field text with bold green label + plain value (all `addField`/setter paths). |
| `themeResFor(pref, night)` | Settings theme pref + night-mode → platform theme resource. Internal, unit-tested. |
| `escapeXml(s, attr)` / `csvCell(s)` | Export escaping (XML text/attrs, CSV quoting). Internal, unit-tested. |
| `saveBytesToDownloads(...)` | Writes export bytes to Downloads/SystemInfoExports (MediaStore API 29+; app-specific dir below). |
| `addCapacityBar` / `updateCapacityBar` / `capacityPercent` | Summary capacity bars: green RAM / amber Swap / blue Storage fill = used fraction on grey rounded track; text keeps used/total/free/% numbers. Percent helper internal + unit-tested. |
| `showSettings()` / `refreshDynamicValues()` / `exportAll(format)` | Settings dialog; timer tick (battery/network/cellular/uptime/Summary dynamics); MD/XML/TXT/CSV/PDF builders + PDF painter. |

## 4. Location permission flow (Network section)

1. `onCreate` → `addNetworkSection()` → `refreshWifiFields()`.
2. Neither grant → all ten Wi-Fi detail rows read `Location permission denied`;
   `onCreate` then requests `ACCESS_FINE_LOCATION` + `ACCESS_COARSE_LOCATION`,
   plus `NEARBY_WIFI_DEVICES` on API 33+ (request code 1). "Granted" means
   fine location **or** (API 33+) nearby-Wi-Fi — see `wifiAccessGranted()`.
   On API 33+ the system shows the location and nearby-devices dialogs
   sequentially (observed on device); either grant refreshes the rows.
   `permissionRequestInFlight` guards `onUserLeaveHint` while a system
   permission dialog is up — without it, granting finished the Activity
   (device-reported bug, fixed).
3. `onRequestPermissionsResult(1)` → `refreshWifiFields()` again:
   - still denied → rows stay `Location permission denied`;
   - granted but `WifiManager.connectionInfo` is null, SSID empty, or
     `<unknown ssid>` (not on Wi-Fi / redacted) → all rows `Unavailable`;
   - granted with a real SSID → rows filled per §6.4.

There is no re-ask button or Settings intent; relaunching re-requests while
ungranted. Connection Type needs no permission and is always populated.

### 4.1 Settings & refresh timer

`SharedPreferences("settings")`: `theme` (`system` default/`dark`/`black`/
`light`/`sepia`), `keep_running` (default false), `refresh_seconds`
(default 60, clamped 5–600; legacy `refresh_minutes` migrated on read),
`sensor_run_seconds` (default 300, clamped 5–3600). Theme picker is a row
of colour-swatch options (System half-dark/half-light gradient, Dark, Black,
Light, Sepia) with radio indicators; Black/Sepia are `res/values/themes.xml`
styles over platform Material themes. Refresh and sensor durations are
minute+second `EditText`s; refresh < 60 s shows a red battery warning,
live-sensor run time always shows one, and the keep-running warning is
red with an explicit confirmation on newly enabling it.
Theme resolves via `themeResFor` + `setTheme` before content; light status/
nav-bar icons are requested via `WindowInsetsController` **after**
`setContentView` (calling it earlier NPEs — decor view doesn't exist yet;
found by device testing). A `Handler` timer fires every `refresh_seconds`:
re-reads battery fields, connection type, Wi-Fi rows, cellular rows, uptime,
and Summary dynamics (RAM/swap/storage capacity bars, battery health,
refresh rate). Sensor Data streams are event-driven separately (§5.9) and unaffected.
Saving interval restarts the timer; changing theme recreates the Activity.
The keep-running checkbox carries a battery-usage warning, and *saving with
it newly checked* requires confirming a warning dialog (“increase battery
usage by a lot”) before the preference is applied.
`AppsActivity` applies the same theme pref.

### 4.2 Export (overflow menu → Export as…)

Exports every field's current on-screen text (Summary + all section bodies
via `collectBodyTexts`, buttons excluded) — so folded System Features and
off sensor rows export their current lines. Formats: **MD** (`#` title,
`##` sections, `- **Label:** value`), **XML** (`<section><field label>`),
**TXT** (`# Section` + `Label: value` lines), **CSV** (`section,label,value`
quoted), **PDF** (`PdfDocument`, A4, bold section headers, wrapped lines,
paginated). Files `system-info_yyyyMMdd_HHmmss.<ext>` are written to
`Downloads/SystemInfoExports` via MediaStore (API 29+, no permission) or the
app-specific external directory on older APIs; a Toast confirms the path.

## 5. Section field inventory (native sources)

Labels carry over from the Flutter app's original 57 fields, plus the
expansion fields below (88 total). Every value is a launch snapshot
except Display (configuration-driven).

### 5.1 Device — `Build.*` + framework services (40 fields)

| Label | Source |
|---|---|
| Android Version | `Build.VERSION.RELEASE` |
| API Level | `Build.VERSION.SDK_INT` |
| BaseOS | `Build.VERSION.BASE_OS` if SDK ≥ 27 else `Unavailable` (usually empty → `Unavailable`) |
| Board | `Build.BOARD` |
| Bootloader | `Build.BOOTLOADER` |
| Brand | `Build.BRAND` |
| Code Name | `Build.VERSION.CODENAME` |
| CPU Architecture | `Build.SUPPORTED_ABIS` joined |
| Device | `Build.DEVICE` |
| Display | `Build.DISPLAY` (build display id, not screen metrics) |
| Fingerprint | `Build.FINGERPRINT` |
| Hardware | `Build.HARDWARE` |
| Host | `Build.HOST` |
| ID | `Build.ID` |
| Incremental | `Build.VERSION.INCREMENTAL` |
| Is Low Ram Device | `ActivityManager.isLowRamDevice()` |
| Is Physical Device? | Heuristic: false if fingerprint starts `generic`/contains `emulator`, or model contains `emulator`/`sdk`, or hardware contains `goldfish`/`ranchu`/`emulator`, or product contains `sdk`/`emulator`, or manufacturer is `unknown` |
| Manufacturer | `Build.MANUFACTURER` |
| Model | `Build.MODEL` |
| Product | `Build.PRODUCT` |
| Name | `Settings.Global.DEVICE_NAME` (user-set device name; changed from plugin source, §9) |
| Supported 32 Bit Abis | `Build.SUPPORTED_32_BIT_ABIS` joined |
| Supported 64 Bit Abis | `Build.SUPPORTED_64_BIT_ABIS` joined |
| Preview SDK | `Build.VERSION.PREVIEW_SDK_INT` |
| Available RAM Size | `ActivityManager.MemoryInfo.availMem` → `formatBytes` |
| Physical RAM Size | `ActivityManager.MemoryInfo.totalMem` → `formatBytes` |
| MemAvailable | `/proc/meminfo` `MemAvailable` (kB) → `formatBytes` |
| Swap Total | `/proc/meminfo` `SwapTotal` (kB) → `formatBytes` |
| Swap Free | `/proc/meminfo` `SwapFree` (kB) → `formatBytes` |
| Security Patch | `Build.VERSION.SECURITY_PATCH` |
| Free Disk Size | `StatFs(Environment.getDataDirectory()).availableBytes` → `formatBytes` |
| Total Disk Size | `StatFs(...).totalBytes` → `formatBytes` |
| System Features | `PackageManager.systemAvailableFeatures` names, sorted, joined with newlines (single multiline row) |
| Tags | `Build.TAGS` |
| Type | `Build.TYPE` |
| Kernel Version | `System.getProperty("os.version")` |
| Build Time | `Build.TIME` formatted `yyyy-MM-dd HH:mm` (`Locale.US`); 0 → `Unavailable` |
| Build User | `Build.USER` |
| VM Runtime | `java.vm.name` + `java.vm.version` system properties |
| Uptime | `SystemClock.uptimeMillis()` → `formatUptime` |

### 5.2 Display — `DisplayMetrics` + `Configuration` (15 fields, top-level section)

| Label | Source |
|---|---|
| Logical Resolution | `widthPixels/density × heightPixels/density` (rounded) + `dp` |
| Physical Resolution | `widthPixels × heightPixels` + `px` |
| Pixel Ratio | `density` formatted `%.2f` + `x` (`Locale.US`) |
| Density | Bucket by `densityDpi` (<140 ldpi, <200 mdpi, <280 hdpi, <400 xhdpi, <560 xxhdpi, else xxxhdpi) + ` (N dpi)` |
| Status Bar Height | Framework dimen `status_bar_height` → dp (§3) |
| Bottom Inset | Framework dimen `navigation_bar_height` → dp (§3) |
| Orientation | `Configuration.orientation` → Portrait/Landscape/Undefined |
| Text Scale Factor | `Configuration.fontScale` formatted `%.2f` |
| Display Name | `Display.name` (default display via `DisplayManager`) |
| Refresh Rate | `Display.refreshRate` → `formatRefreshRate` |
| Supported Refresh Rates | `Display.supportedModes` refresh rates → `formatRefreshRates` |
| HDR Supported | API 26+: `HdrCapabilities.supportedHdrTypes` non-empty; below → `Unavailable` |
| HDR Max Luminance | API 26+: `HdrCapabilities.desiredMaxLuminance` → `N nits` |
| Screen Diagonal | `sqrt((w/xdpi)² + (h/ydpi)²)` inches, `%.2f in`; non-positive dpi → `Unavailable` |
| OpenGL ES Version | `ActivityManager.deviceConfigurationInfo.reqGlEsVersion` → `glEsVersionString` |

### 5.3 Battery — sticky intent snapshot (7 fields)

`registerReceiver(null, ACTION_BATTERY_CHANGED)` read once in `onCreate`:

| Label | Source |
|---|---|
| Level | `EXTRA_LEVEL × 100 / EXTRA_SCALE` + `%`; `Unknown` if intent/extras missing |
| State | `EXTRA_STATUS` → `batteryStatusLabel` (`charging`/`discharging`/`full`/`connectedNotCharging`/`unknown`) |
| Health | `EXTRA_HEALTH` → `batteryHealthLabel`; intent missing → `Unknown` |
| Temperature | `EXTRA_TEMPERATURE` (tenths °C) → `%.1f °C`; missing sentinel → `Unavailable` |
| Voltage | `EXTRA_VOLTAGE` → `N mV`; ≤0 → `Unavailable` |
| Technology | `EXTRA_TECHNOLOGY` (e.g. `Li-poly`) |
| Plugged | `EXTRA_PLUGGED` bitmask → `pluggedLabel` (`AC, USB, Wireless, Dock` / `Not plugged`) |

### 5.4 Network — `ConnectivityManager` + `WifiManager` + `NetworkInterface` (11 fields)

| Label | Source / fallback |
|---|---|
| Connection Type | `activeNetwork` capabilities transports joined `, ` using Flutter-era names: `wifi`, `mobile` (cellular), `ethernet`, `bluetooth`, `vpn`; `none` if no active network, `unknown` if no known transport |
| WiFi Name (SSID) | `WifiManager.connectionInfo.ssid` (quotes trimmed); §4 fallbacks |
| WiFi BSSID | `connectionInfo.bssid` |
| IPv4 Address | `connectionInfo.ipAddress` int → `intToIp`; 0 → `Unavailable` |
| IPv6 Address | First **global** `Inet6Address` on a `wlan*` interface, else first link-local (`NetworkInterface` enumeration), zone id stripped; prefers global over `fe80::`. None → `Unavailable` |
| Gateway | `WifiManager.dhcpInfo.gateway` int → `intToIp`; 0 → `Unavailable` |
| Subnet Mask | `dhcpInfo.netmask` if non-zero, else `netmaskFromPrefix` of the active network's IPv4 **prefix length** (`LinkProperties`); `dhcpInfo.netmask` is 0 on modern Android (seen on device) |
| Wifi Broadcast | From DHCP netmask (`ipv4 or ~netmask`) if present, else `broadcastFromIpv4` with the LinkProperties prefix |
| Link Speed | `WifiInfo.linkSpeed` → `N Mbps`; ≤0 → `Unavailable` |
| WiFi Frequency | `WifiInfo.frequency` → `N MHz`; ≤0 → `Unavailable` |
| Signal Strength (RSSI) | `WifiInfo.rssi` → `N dBm`; ≤ −127 → `Unavailable` |

Deprecated-API note: `connectionInfo`/`dhcpInfo` are deprecated since
API 31 and may return redacted/zero values on newer Android versions
despite permission (see AGENTS.md §9.1). IPv6 enumeration needs no permission.

### 5.5 CPU — kernel files via `getCpuInfo()` (11 fields)

Same keys/sources/formatting as the Flutter era's Kotlin channel handler,
now a plain internal function (no platform channel):

| Key (UI label) | Source | Transform |
|---|---|---|
| `availableCores` (Available Cores) | `Runtime.availableProcessors()` | `toString()` |
| `totalCores` (Total Cores) | `/sys/devices/system/cpu/possible` | `"0-7"` → last+1; fallback `availableCores` |
| `governor` (Governor) | `/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor` | trimmed verbatim |
| `maxFrequency` (Max Frequency) | `/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq` (kHz) | `2.84GHz (2841MHz)` (GHz 2dp HALF_UP) |
| `minFrequency` (Min Frequency) | `/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_min_freq` (kHz) | `N MHz` |
| `hardware` (Hardware) | `/proc/cpuinfo` `Hardware:` line | text after `:` |
| `features` (CPU Features) | `/proc/cpuinfo` `Features:`/`flags:` line | text after `:` |
| `modelName` (Model Name) | `/proc/cpuinfo` `model name:` line (x86; `Unavailable` on ARM) | text after `:` |
| `kernelArchitecture` (Kernel Architecture) | `/proc/cpuinfo` `CPU architecture:` line | text after `:` |
| `bogoMips` (BogoMIPS) | `/proc/cpuinfo` `BogoMIPS:` line | text after `:` |
| Per-Core Max Frequencies | `/sys/devices/system/cpu/cpuN/cpufreq/cpuinfo_max_freq` for every core | multiline `cpuN: M MHz` (big.LITTLE clusters differ) |

Each read is individually guarded; failures → `Unavailable`. Modern SELinux
policy commonly blocks `/proc/cpuinfo` and parts of `/sys`, so `Unavailable`
is expected on many devices.

### 5.6 Sensors — `SensorManager` (2 fields, no permission)

| Label | Source |
|---|---|
| Sensor Count | `SensorManager.getSensorList(TYPE_ALL).size` |
| Sensors | One line per sensor: `name (vendor) [type]` (names/vendors trimmed; common types labelled via `sensorTypeLabel`, OEM types show `type N`) |

Enumeration only — no sensor stream is ever opened. No permission required.

### 5.7 Camera — `CameraManager` characteristics (2 fields, no permission)

| Label | Source |
|---|---|
| Camera Count | `CameraManager.cameraIdList.size` |
| Cameras | One line per camera: `#id: Facing, N MP, F mm, flash` (segments omitted when the characteristic is absent; per-camera failures → `#id: Unavailable`) |

Reading characteristics needs no `CAMERA` permission (only *opening* a camera
does, which this app never does). Facing via `cameraFacingLabel`;
megapixels from `SENSOR_INFO_PIXEL_ARRAY_SIZE`; focal length from
`LENS_INFO_AVAILABLE_FOCAL_LENGTHS[0]`; flash from `FLASH_INFO_AVAILABLE`.

### 5.8 Cellular — `TelephonyManager` (12 fields, optional phone permission)

Permissionless: Telephony Available (`FEATURE_TELEPHONY`), Telephony Features
(package features starting `android.hardware.telephony`). The remaining ten
fields need `READ_PHONE_STATE`, requested only via the section's
**Grant phone permission for radio details** button (request code 2;
`refreshCellularFields()` on grant, `Phone permission denied` on denial,
per-field `Unavailable` on getter failure):

| Label | Source |
|---|---|
| Phone Count (SIM Slots) | `TelephonyManager.phoneCount` |
| Active Subscriptions | `SubscriptionManager.activeSubscriptionInfoCount` |
| SIM States | per-slot `getSimState(slot)` → `simStateLabel` |
| Network Operator | `networkOperatorName` |
| Network Country (ISO) | `networkCountryIso` |
| Phone Type | `phoneType` → `phoneTypeLabel` (GSM/CDMA/SIP) |
| Data / Voice Network Technology | `dataNetworkType` / `voiceNetworkType` (API 30+) → `networkTypeLabel` (2G/3G/4G LTE/5G NR…) |
| Roaming | `isNetworkRoaming` |
| Serving Cell Band | `allCellInfo` (also needs location): LTE EARFCN+bandwidth / NRARFCN / GSM ARFCN / WCDMA / CDMA |

No identifier APIs (IMEI/serial/number) are called. Full modem band tables
have no public API; the serving cell is the most specific public signal.
**Publisher note:** Play requires a Sensitive permissions declaration for
`READ_PHONE_STATE` in Play Console. Summary-box SIM/Cellular-Tech fields are
best-effort reads of the same APIs (launch snapshot).

### 5.9 Sensor Data (live) — `SensorManager` events

One row per sensor: human-readable label+value `TextView` (weighted;
`humanSensorLabel` — type name · vendor · Wakeup, falling back to the raw
name for OEM types) + red **`!`** error indicator (hidden unless start
failed) + **`i`** toggle (switches the row to the raw HAL name via
`rawSensorLabel`) + **Start/Stop** button (tagged `btn`, excluded from
copy/export traversal). All rows start `Off`. Start registers a per-row
`SensorEventListener` at 200 ms sampling (~5 Hz), sets the button to Stop,
and schedules auto-stop after `sensor_run_seconds` (Settings, default
300 s); Stop unregisters, cancels the timer, resets the row to `Off`.
Registration failure → red `!` (tap for the reason dialog; no toast).
An always-visible controls row under the section header offers
**Start All / Stop All** and an on-count, usable while collapsed. Values
formatted `%.3f` joined with `, `. Auto-stop device-verified (15 s setting:
34 on → 0 on).

**Lifecycle:** `onBackPressed` finishes the Activity (stopping all sensors)
unless the keep-running-in-background setting is on, in which case it calls
`moveTaskToBack(true)` and sensors keep reporting in the background.
`onUserLeaveHint` likewise finishes when leaving via Home/recents (unless
keep-running, or launching a sibling Activity — `suppressLeaveFinish`).
`onDestroy` always stops sensors and cancels pending callbacks.

### 5.10 Installed Apps — `AppsActivity`

Main screen's Installed Apps section has one tappable row opening
`AppsActivity`: `EditText` search (label/package substring, live filter) +
`ListView` loaded on a background thread via
`PackageManager.getInstalledApplications(0)`, sorted **system apps first,
then label A–Z**. Rows show `Label — package (System|User) · vX`. Tapping a
row opens a dialog (package, version, type, split warning) with
**Backup APK**: copies `ApplicationInfo.sourceDir` (base APK) to
`Downloads/SystemInfoBackups/<Label>_<package>.apk` via `MediaStore`
(API 29+, no permission) or the app-specific external dir (older APIs).
Split apps back up base-only with a warning. **No `QUERY_ALL_PACKAGES`**
(Play-restricted): Android package visibility limits the list (97 apps on
the test device). `.aab` creation from an installed app is not possible.
Launching it sets `suppressLeaveFinish` so close-on-leave doesn't finish
MainActivity behind it; Back from Apps returns to Main.

## 6. Permissions & privacy

App code makes **no network requests** and collects/transmits nothing.
The expansion fields (sensors, cameras, battery extras, display modes,
kernel files) need **no additional permissions**: every new API is
permissionless enumeration/reads. Deliberately excluded for Play policy
and privacy: hardware identifiers (IMEI/serial/Android ID/advertising ID/
device MAC), `QUERY_ALL_PACKAGES`, `READ_PHONE_STATE`, `CAMERA`,
`RECORD_AUDIO` (see AGENTS.md §7.8).

| Permission | Type | Why |
|---|---|---|
| `ACCESS_FINE_LOCATION` | Dangerous (runtime) | Android requires it to reveal Wi-Fi SSID/BSSID; requested in `onCreate` when ungranted (§4) |
| `ACCESS_COARSE_LOCATION` | Dangerous (runtime) | Requested alongside fine location |
| `NEARBY_WIFI_DEVICES` | Dangerous (runtime, API 33+) | Android 13+ alternative path to Wi-Fi SSID/details; declared with `neverForLocation` flag. Either this or fine location unlocks the Wi-Fi rows |
| `READ_PHONE_STATE` | Dangerous (runtime, **optional**) | Cellular section only, requested from its grant button: SIM slots/states, subscriptions, operator, radio tech, serving band. Never identifiers. **Play Console Sensitive permissions declaration required** |
| `ACCESS_NETWORK_STATE` | Normal | Read active-network transports |
| `ACCESS_WIFI_STATE` | Normal | Read Wi-Fi connection/DHCP info |
| `INTERNET` | Normal | Retained release-build safeguard for local interface enumeration; never used for internet access |

Removed vs Flutter era: `CHANGE_NETWORK_STATE` (plugin-internal),
`READ_PHONE_STATE` (declared, unused), telephony feature declaration,
`PROCESS_TEXT` queries (Flutter engine), `REQUEST_INSTALL_PACKAGES`
stripping (was only needed to cancel a plugin-added permission).

## 7. Dependencies

**None at runtime.** No third-party libraries, no AndroidX. Only the Kotlin
standard library (implicit). Test-only: JUnit 4 (`testImplementation`,
never packaged in the APK). Framework APIs only: `Build`, `ActivityManager`,
`StatFs`, `Settings.Global`, `DisplayMetrics`/`Configuration`,
`ConnectivityManager`, `WifiManager`, `NetworkInterface`,
`DisplayManager`/`Display`, `SensorManager`, `CameraManager`, `SystemClock`,
sticky battery intent, `/proc`+`/sys` file reads.

## 8. Build configuration

| Item | Value |
|---|---|
| Gradle wrapper | `8.14` (`android/gradle/wrapper/`, scripts + jar committed) |
| AGP / Kotlin | `8.11.1` / `2.2.20` (`android/build.gradle.kts` plugin block, applied in app module) |
| Repositories | google + mavenCentral (+ gradlePluginPortal for plugins) via `settings.gradle.kts`; `FAIL_ON_PROJECT_REPOS` |
| namespace / applicationId | `com.ni6hant.systeminfo` (unchanged from Flutter era = Play id) |
| compileSdk / targetSdk / minSdk | 36 / 36 / **24** (pinned; was `flutter.minSdkVersion`) |
| Java / Kotlin target | 17 |
| Version | `versionName "2.0.0"`, `versionCode 14` in `app/build.gradle.kts` (first native Play release; Flutter consumed ≤ 13, **next upload must exceed 14**). Signed APK+AAB built via `assembleRelease bundleRelease`; see CHANGELOG.md for artifact hashes |
| Release | minify + shrinkResources, `proguard-android-optimize.txt` + `app/proguard-rules.pro` (near-empty, in-repo since rewrite) |
| Signing | **External only:** no signing configured in `app/build.gradle.kts` (plain release = unsigned). Signed builds via `android/built_version.bat` + `android/signing.init.gradle`, which injects an external `keystore.properties` (`storeFile`/`storePassword`/`keyAlias`/`keyPassword`; path from arg, `BIHARI_KEYSTORE_PROPERTIES`, or the script's default dir) as the `release` signing config. No key material in the repo |
| Theme / icons | `@android:style/Theme.Material`; adaptive launcher icon (mipmap foregrounds + `@color/ic_launcher_background` `#000000` in `res/values/colors.xml`). No layout/style XML files. Source artwork: `assets/app_icon.png` (not packaged) |
| Outputs | `android/app/build/outputs/apk/{debug,release}/`, AAB under `outputs/bundle/release/` |

Build: `cd android` then `.\gradlew.bat assembleDebug|assembleRelease|bundleRelease`
(or open `android/` in Android Studio). Tests: `.\gradlew.bat testDebugUnitTest`
(JVM unit tests for the pure helpers in `SystemInfoHelpersTest.kt`; no
instrumented tests; 22 tests). Measured after the on-device expansion:
debug APK ~1.06 MB, signed release APK ~0.22 MB (R8 minify).

## 9. Migration deltas vs the Flutter implementation (2026-12-19)

| Aspect | Flutter era | Native (current) |
|---|---|---|
| Code | `lib/main.dart` single file + plugins + Kotlin channel | Single `MainActivity.kt`, framework APIs only |
| Dependencies | 8 pub packages (2 unused, 1 import-unused) | None |
| UI | MaterialApp, collapsible `InfoSection`s, `InfoCard` + explanation bottom sheets | Programmatic ScrollView/LinearLayout rows, always visible |
| Explanations | Required `?` sheet per field | **Removed** (bare-minimum trade-off) |
| Display section | Nested inside Device | Top-level section |
| Battery | Level snapshot, State live stream (never disposed) | Both snapshot at launch |
| System Features | Collapsible bulleted sublist (`InfoCardList`) | One multiline row |
| CPU data path | MethodChannel `com.ni6hant.systeminfo/cpu` → Kotlin | Internal `getCpuInfo()` function, same sources/formatting |
| Network Play-Store bug | Debug Error card + `_networkError` mitigation | Removed with rewrite; native path device-validated on Android 16 (grant + deny flows, subnet via prefix fallback) but values remain device/version-dependent (§5.4, AGENTS.md §9.1) |
| Permissions | + `CHANGE_NETWORK_STATE`, `READ_PHONE_STATE`, telephony feature, `PROCESS_TEXT` queries, install-packages strip | Fine/coarse location, network/wifi state, `INTERNET` only |
| Versioning | `pubspec.yaml` `1.0.0+13` → Flutter versionCode/Name | `app/build.gradle.kts` `2.0.0`/`14` (first native Play release; next upload > 14) |
| minSdk | `flutter.minSdkVersion` (unpinned) | 24 pinned |
| Platforms | `ios/web/linux/macos/windows` templates present | Android only — folders deleted |
