package com.ni6hant.systeminfo

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.Locale
import kotlin.math.roundToInt

/**
 * System Info — a dependency-free, single-Activity Android app.
 *
 * Shows the same information the previous Flutter app showed (Device,
 * Display, Battery, Network, CPU), read directly from Android framework
 * APIs and the Linux kernel (/proc, /sys). The whole UI is built
 * programmatically: a ScrollView over one vertical LinearLayout of
 * section headers and "Label: value" rows. Values are selectable so
 * specs can be copied out. Everything is a launch-time snapshot except
 * display metrics, which follow the configuration.
 */
class MainActivity : Activity() {

    companion object {
        private const val REQUEST_LOCATION = 1
    }

    // Wi-Fi detail views awaiting a location-permission decision,
    // keyed ssid/bssid/ipv4/ipv6/gateway/subnet/broadcast.
    private val wifiFields = mutableMapOf<String, Pair<String, TextView>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(16)
            setPadding(pad, pad, pad, pad)
        }
        setContentView(ScrollView(this).apply { addView(container) })

        addDeviceSection(container)
        addDisplaySection(container)
        addBatterySection(container)
        addNetworkSection(container)
        addCpuSection(container)

        // Android gates Wi-Fi SSID/BSSID behind location permission (or,
        // on Android 13+, NEARBY_WIFI_DEVICES). The Network section already
        // shows the denied state; on grant, the callback refreshes it.
        if (!wifiAccessGranted()) {
            val permissions = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
            if (Build.VERSION.SDK_INT >= 33) {
                permissions += Manifest.permission.NEARBY_WIFI_DEVICES
            }
            requestPermissions(permissions.toTypedArray(), REQUEST_LOCATION)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_LOCATION) refreshWifiFields()
    }

    // ------------------------------------------------------------------
    // UI helpers
    // ------------------------------------------------------------------

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun addSection(container: LinearLayout, title: String) {
        container.addView(TextView(this).apply {
            text = title
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(129, 199, 132))
            setPadding(0, dp(24), 0, dp(8))
        })
    }

    private fun addField(container: LinearLayout, label: String, value: String): TextView {
        val view = TextView(this).apply {
            text = "$label: $value"
            textSize = 14f
            setPadding(0, 0, 0, dp(6))
            setTextIsSelectable(true)
        }
        container.addView(view)
        return view
    }

    private fun addWifiField(container: LinearLayout, key: String, label: String) {
        val view = addField(container, label, "…")
        wifiFields[key] = label to view
    }

    private fun setWifiField(key: String, value: String) {
        wifiFields[key]?.let { (label, view) -> view.text = "$label: $value" }
    }

    private fun setAllWifiFields(value: String) {
        wifiFields.keys.forEach { setWifiField(it, value) }
    }

    // ------------------------------------------------------------------
    // Device — android.os.Build framework fields + ActivityManager/RAM/disk
    // ------------------------------------------------------------------

    private fun addDeviceSection(container: LinearLayout) {
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)
        val stat = StatFs(Environment.getDataDirectory().path)
        val features = packageManager.systemAvailableFeatures
            ?.mapNotNull { it.name }?.sorted()

        addSection(container, "Device")
        addField(container, "Android Version", Build.VERSION.RELEASE.orUnavailable())
        addField(container, "API Level", Build.VERSION.SDK_INT.toString())
        addField(
            container, "BaseOS",
            if (Build.VERSION.SDK_INT >= 27) Build.VERSION.BASE_OS.orUnavailable() else "Unavailable"
        )
        addField(container, "Board", Build.BOARD.orUnavailable())
        addField(container, "Bootloader", Build.BOOTLOADER.orUnavailable())
        addField(container, "Brand", Build.BRAND.orUnavailable())
        addField(container, "Code Name", Build.VERSION.CODENAME.orUnavailable())
        addField(container, "CPU Architecture", Build.SUPPORTED_ABIS.orUnavailableJoined())
        addField(container, "Device", Build.DEVICE.orUnavailable())
        addField(container, "Display", Build.DISPLAY.orUnavailable())
        addField(container, "Fingerprint", Build.FINGERPRINT.orUnavailable())
        addField(container, "Hardware", Build.HARDWARE.orUnavailable())
        addField(container, "Host", Build.HOST.orUnavailable())
        addField(container, "ID", Build.ID.orUnavailable())
        addField(container, "Incremental", Build.VERSION.INCREMENTAL.orUnavailable())
        addField(container, "Is Low Ram Device", activityManager.isLowRamDevice.toString())
        addField(container, "Is Physical Device?", isPhysicalDevice().toString())
        addField(container, "Manufacturer", Build.MANUFACTURER.orUnavailable())
        addField(container, "Model", Build.MODEL.orUnavailable())
        addField(container, "Product", Build.PRODUCT.orUnavailable())
        addField(
            container, "Name",
            Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME).orUnavailable()
        )
        addField(container, "Supported 32 Bit Abis", Build.SUPPORTED_32_BIT_ABIS.orUnavailableJoined())
        addField(container, "Supported 64 Bit Abis", Build.SUPPORTED_64_BIT_ABIS.orUnavailableJoined())
        addField(container, "Preview SDK", Build.VERSION.PREVIEW_SDK_INT.toString())
        addField(container, "Available RAM Size", formatBytes(memory.availMem))
        addField(container, "Physical RAM Size", formatBytes(memory.totalMem))
        addField(container, "Security Patch", Build.VERSION.SECURITY_PATCH.orUnavailable())
        addField(container, "Free Disk Size", formatBytes(stat.availableBytes))
        addField(container, "Total Disk Size", formatBytes(stat.totalBytes))
        addField(
            container, "System Features",
            if (features.isNullOrEmpty()) "Unavailable" else features.joinToString("\n")
        )
        addField(container, "Tags", Build.TAGS.orUnavailable())
        addField(container, "Type", Build.TYPE.orUnavailable())
    }

    /** Heuristic emulator check, mirroring the old device_info_plus logic. */
    private fun isPhysicalDevice(): Boolean {
        val fingerprint = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        val product = Build.PRODUCT.lowercase()
        return !(fingerprint.startsWith("generic") || fingerprint.contains("emulator") ||
            model.contains("emulator") || model.contains("sdk") ||
            hardware.contains("goldfish") || hardware.contains("ranchu") ||
            hardware.contains("emulator") ||
            product.contains("sdk") || product.contains("emulator") ||
            Build.MANUFACTURER.lowercase() == "unknown")
    }

    // ------------------------------------------------------------------
    // Display — DisplayMetrics + Configuration
    // ------------------------------------------------------------------

    private fun addDisplaySection(container: LinearLayout) {
        val dm = resources.displayMetrics
        val cfg = resources.configuration
        addSection(container, "Display")
        addField(
            container, "Logical Resolution",
            "${(dm.widthPixels / dm.density).roundToInt()} x ${(dm.heightPixels / dm.density).roundToInt()} dp"
        )
        addField(container, "Physical Resolution", "${dm.widthPixels} x ${dm.heightPixels} px")
        addField(container, "Pixel Ratio", String.format(Locale.US, "%.2f", dm.density) + "x")
        addField(container, "Density", "${densityBucket(dm.densityDpi)} (${dm.densityDpi} dpi)")
        addField(container, "Status Bar Height", dimenDp("status_bar_height"))
        addField(container, "Bottom Inset", dimenDp("navigation_bar_height"))
        addField(
            container, "Orientation",
            when (cfg.orientation) {
                Configuration.ORIENTATION_LANDSCAPE -> "Landscape"
                Configuration.ORIENTATION_PORTRAIT -> "Portrait"
                else -> "Undefined"
            }
        )
        addField(container, "Text Scale Factor", String.format(Locale.US, "%.2f", cfg.fontScale))
    }

    private fun dimenDp(name: String): String {
        val id = resources.getIdentifier(name, "dimen", "android")
        if (id == 0) return "Unavailable"
        return "${(resources.getDimensionPixelSize(id) / resources.displayMetrics.density).roundToInt()} dp"
    }

    // ------------------------------------------------------------------
    // Battery — one-shot read of the sticky ACTION_BATTERY_CHANGED intent
    // ------------------------------------------------------------------

    private fun addBatterySection(container: LinearLayout) {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val state = when (intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "connectedNotCharging"
            else -> "unknown"
        }
        addSection(container, "Battery")
        addField(container, "Level", if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "Unknown")
        addField(container, "State", state)
    }

    // ------------------------------------------------------------------
    // Network — ConnectivityManager transports + WifiManager details.
    // SSID/BSSID/IP need location permission (see onCreate); without it
    // every Wi-Fi field reads "Location permission denied", and those
    // fields refresh in place if the user grants it.
    // ------------------------------------------------------------------

    private fun addNetworkSection(container: LinearLayout) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val transports = mutableListOf<String>()
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports += "wifi"
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports += "mobile"
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports += "ethernet"
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) transports += "bluetooth"
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports += "vpn"
        }
        addSection(container, "Network")
        addField(
            container, "Connection Type",
            if (caps == null) "none" else transports.joinToString(", ").ifEmpty { "unknown" }
        )
        addWifiField(container, "ssid", "WiFi Name (SSID)")
        addWifiField(container, "bssid", "WiFi BSSID")
        addWifiField(container, "ipv4", "IPv4 Address")
        addWifiField(container, "ipv6", "IPv6 Address")
        addWifiField(container, "gateway", "Gateway")
        addWifiField(container, "subnet", "Subnet Mask")
        addWifiField(container, "broadcast", "Wifi Broadcast")
        refreshWifiFields()
    }

    @Suppress("DEPRECATION") // WifiManager connection/DHCP accessors (no lighter public API)
    private fun refreshWifiFields() {
        if (!wifiAccessGranted()) {
            setAllWifiFields("Location permission denied")
            return
        }
        val wifi = getSystemService(Context.WIFI_SERVICE) as WifiManager
        val info = wifi.connectionInfo
        val ssid = info?.ssid?.trim('"')
        if (info == null || ssid.isNullOrEmpty() || ssid == "<unknown ssid>") {
            setAllWifiFields("Unavailable")
            return
        }
        val ipv4 = info.ipAddress
        val dhcp = wifi.dhcpInfo
        val gateway = dhcp?.gateway ?: 0
        val netmask = dhcp?.netmask ?: 0
        setWifiField("ssid", ssid)
        setWifiField("bssid", info.bssid.orUnavailable())
        setWifiField("ipv4", if (ipv4 == 0) "Unavailable" else intToIp(ipv4))
        setWifiField("ipv6", findIpv6())
        setWifiField("gateway", if (gateway == 0) "Unavailable" else intToIp(gateway))
        setWifiField("subnet", if (netmask == 0) "Unavailable" else intToIp(netmask))
        setWifiField(
            "broadcast",
            if (ipv4 == 0 || netmask == 0) "Unavailable" else intToIp(ipv4 or netmask.inv())
        )
    }

    private fun findIpv6(): String {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (iface in interfaces.filter { it.name.startsWith("wlan") }) {
                for (addr in Collections.list(iface.inetAddresses)) {
                    if (addr is Inet6Address) {
                        return addr.hostAddress?.substringBefore('%') ?: "Unavailable"
                    }
                }
            }
        } catch (e: Exception) {
            // Enumeration can throw on locked-down devices; fall through.
        }
        return "Unavailable"
    }

    /**
     * Wi-Fi details are readable with fine location (all versions) or, on
     * Android 13+, with NEARBY_WIFI_DEVICES instead. Either grant suffices;
     * the denied message stays the same for simplicity.
     */
    private fun wifiAccessGranted(): Boolean {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            return true
        }
        return Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
    }

    // ------------------------------------------------------------------
    // CPU — read straight from the Linux kernel (/proc, /sys).
    // Per-field failures degrade to "Unavailable": modern Android SELinux
    // policy blocks many of these paths, so that outcome is normal.
    // ------------------------------------------------------------------

    private fun addCpuSection(container: LinearLayout) {
        val cpu = getCpuInfo()
        addSection(container, "CPU")
        addField(container, "Available Cores", cpu["availableCores"] ?: "Unavailable")
        addField(container, "Total Cores", cpu["totalCores"] ?: "Unavailable")
        addField(container, "Max Frequency", cpu["maxFrequency"] ?: "Unavailable")
        addField(container, "Min Frequency", cpu["minFrequency"] ?: "Unavailable")
        addField(container, "Governor", cpu["governor"] ?: "Unavailable")
        addField(container, "Hardware", cpu["hardware"] ?: "Unavailable")
        addField(container, "CPU Features", cpu["features"] ?: "Unavailable")
    }

    private fun getCpuInfo(): Map<String, String> {
        val info = mutableMapOf<String, String>()

        // Cores currently available to the runtime (some may be hotplugged off).
        info["availableCores"] = Runtime.getRuntime().availableProcessors().toString()

        // Total cores incl. offline ones: /sys/.../possible is "0-7" for 8 cores.
        info["totalCores"] = try {
            parseTotalCores(
                File("/sys/devices/system/cpu/possible").readText(),
                info["availableCores"] ?: "Unavailable"
            )
        } catch (e: Exception) {
            info["availableCores"] ?: "Unavailable"
        }

        info["governor"] = try {
            File("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor").readText().trim()
        } catch (e: Exception) {
            "Unavailable"
        }

        info["maxFrequency"] = try {
            val khz = File("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            val mhz = khz / 1000
            val ghz = khz / 1_000_000.0
            "${ghz.toBigDecimal().setScale(2, java.math.RoundingMode.HALF_UP)}GHz (${mhz}MHz)"
        } catch (e: Exception) {
            "Unavailable"
        }

        info["minFrequency"] = try {
            val khz = File("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_min_freq").readText().trim().toLong()
            "${khz / 1000}MHz"
        } catch (e: Exception) {
            "Unavailable"
        }

        info["hardware"] = try {
            File("/proc/cpuinfo").readText().lines()
                .firstOrNull { it.startsWith("Hardware") }
                ?.substringAfter(":")?.trim() ?: "Unavailable"
        } catch (e: Exception) {
            "Unavailable"
        }

        info["features"] = try {
            File("/proc/cpuinfo").readText().lines()
                .firstOrNull { it.startsWith("Features") || it.startsWith("flags") }
                ?.substringAfter(":")?.trim() ?: "Unavailable"
        } catch (e: Exception) {
            "Unavailable"
        }

        return info
    }

}

private fun String?.orUnavailable(): String = if (isNullOrEmpty()) "Unavailable" else this

private fun Array<String>?.orUnavailableJoined(): String =
    if (isNullOrEmpty()) "Unavailable" else joinToString(", ")

// ----------------------------------------------------------------------
// Pure helpers below are internal (not private) so JVM unit tests in the
// same module can exercise them. They have no Android dependencies.
// ----------------------------------------------------------------------

/** Bytes → "120.0 GB" (1024-based). */
internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unit])
}

/** Android WifiManager ints pack IPv4 little-endian (low byte first). */
internal fun intToIp(value: Int): String =
    "${value and 0xFF}.${(value shr 8) and 0xFF}.${(value shr 16) and 0xFF}.${(value shr 24) and 0xFF}"

internal fun densityBucket(dpi: Int): String = when {
    dpi < 140 -> "ldpi"
    dpi < 200 -> "mdpi"
    dpi < 280 -> "hdpi"
    dpi < 400 -> "xhdpi"
    dpi < 560 -> "xxhdpi"
    else -> "xxxhdpi"
}

/**
 * Parses /sys/devices/system/cpu/possible ("0-7" for 8 cores).
 * Falls back when the format is unexpected (single-core "0", garbage, null).
 */
internal fun parseTotalCores(possible: String?, fallback: String): String {
    val parts = possible?.trim()?.split("-") ?: return fallback
    if (parts.size != 2) return fallback
    val last = parts.last().toIntOrNull() ?: return fallback
    return (last + 1).toString()
}
