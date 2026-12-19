package com.ni6hant.systeminfo

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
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
import android.os.SystemClock
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import android.hardware.display.DisplayManager
import android.view.Display
import android.widget.TextView
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.Collections
import java.text.SimpleDateFormat
import java.util.Date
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
        // TargetSdk 35+ enforces edge-to-edge: the content starts behind the
        // action bar (first rows clipped, seen on device) and the opt-out
        // setDecorFitsSystemWindows(true) is ignored there. On API 35+ pad the
        // ScrollView itself by status bar + action bar (top) and navigation
        // bar (bottom); on API 30-34 the classic opt-out still works.
        val scrollView = ScrollView(this)
        if (Build.VERSION.SDK_INT >= 35) {
            fun dimenPx(name: String): Int {
                val id = resources.getIdentifier(name, "dimen", "android")
                return if (id == 0) 0 else resources.getDimensionPixelSize(id)
            }
            val ta = theme.obtainStyledAttributes(intArrayOf(android.R.attr.actionBarSize))
            val actionBarPx = ta.getDimensionPixelSize(0, 0)
            ta.recycle()
            scrollView.setPadding(
                0,
                dimenPx("status_bar_height") + actionBarPx,
                0,
                dimenPx("navigation_bar_height")
            )
        } else if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(true)
        }
        scrollView.addView(container)
        setContentView(scrollView)

        addDeviceSection(container)
        addDisplaySection(container)
        addBatterySection(container)
        addNetworkSection(container)
        addCpuSection(container)
        addSensorsSection(container)
        addCameraSection(container)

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
        val memInfo = try {
            parseMemInfo(File("/proc/meminfo").readText())
        } catch (e: Exception) {
            emptyMap()
        }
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
        addField(container, "MemAvailable", memInfo["MemAvailable"]?.let { formatBytes(it * 1024) } ?: "Unavailable")
        addField(container, "Swap Total", memInfo["SwapTotal"]?.let { formatBytes(it * 1024) } ?: "Unavailable")
        addField(container, "Swap Free", memInfo["SwapFree"]?.let { formatBytes(it * 1024) } ?: "Unavailable")
        addField(container, "Security Patch", Build.VERSION.SECURITY_PATCH.orUnavailable())
        addField(container, "Free Disk Size", formatBytes(stat.availableBytes))
        addField(container, "Total Disk Size", formatBytes(stat.totalBytes))
        addField(
            container, "System Features",
            if (features.isNullOrEmpty()) "Unavailable" else features.joinToString("\n")
        )
        addField(container, "Tags", Build.TAGS.orUnavailable())
        addField(container, "Type", Build.TYPE.orUnavailable())
        addField(container, "Kernel Version", System.getProperty("os.version").orUnavailable())
        addField(
            container, "Build Time",
            if (Build.TIME > 0) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(Build.TIME)) else "Unavailable"
        )
        addField(container, "Build User", Build.USER.orUnavailable())
        addField(
            container, "VM Runtime",
            listOfNotNull(System.getProperty("java.vm.name"), System.getProperty("java.vm.version"))
                .joinToString(" ").ifEmpty { "Unavailable" }
        )
        addField(container, "Uptime", formatUptime(SystemClock.uptimeMillis()))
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
        val display = (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .getDisplay(Display.DEFAULT_DISPLAY)
        val diagonalIn = if (dm.xdpi > 0 && dm.ydpi > 0) {
            val w = dm.widthPixels / dm.xdpi
            val h = dm.heightPixels / dm.ydpi
            kotlin.math.sqrt((w * w + h * h).toDouble())
        } else {
            0.0
        }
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
        addField(container, "Display Name", display?.name.orUnavailable())
        addField(container, "Refresh Rate", display?.let { formatRefreshRate(it.refreshRate) } ?: "Unavailable")
        addField(
            container, "Supported Refresh Rates",
            display?.let { formatRefreshRates(it.supportedModes.map { m -> m.refreshRate }.toFloatArray()) }
                ?: "Unavailable"
        )
        addField(
            container, "HDR Supported",
            if (Build.VERSION.SDK_INT >= 26) {
                display?.hdrCapabilities?.supportedHdrTypes?.isNotEmpty()?.toString() ?: "Unavailable"
            } else {
                "Unavailable"
            }
        )
        addField(
            container, "HDR Max Luminance",
            if (Build.VERSION.SDK_INT >= 26) {
                display?.hdrCapabilities?.desiredMaxLuminance?.let { "${it.toInt()} nits" } ?: "Unavailable"
            } else {
                "Unavailable"
            }
        )
        addField(
            container, "Screen Diagonal",
            if (diagonalIn > 0) String.format(Locale.US, "%.2f in", diagonalIn) else "Unavailable"
        )
        addField(
            container, "OpenGL ES Version",
            glEsVersionString(
                (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
                    .deviceConfigurationInfo.reqGlEsVersion
            )
        )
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
        fun extraInt(name: String, default: Int): Int = intent?.getIntExtra(name, default) ?: default
        val level = extraInt(BatteryManager.EXTRA_LEVEL, -1)
        val scale = extraInt(BatteryManager.EXTRA_SCALE, -1)
        val tempTenths = extraInt(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val voltage = extraInt(BatteryManager.EXTRA_VOLTAGE, -1)
        addSection(container, "Battery")
        addField(container, "Level", if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "Unknown")
        addField(container, "State", batteryStatusLabel(extraInt(BatteryManager.EXTRA_STATUS, -1)))
        addField(
            container, "Health",
            if (intent == null) "Unknown" else batteryHealthLabel(extraInt(BatteryManager.EXTRA_HEALTH, -1))
        )
        addField(
            container, "Temperature",
            if (tempTenths == Int.MIN_VALUE) "Unavailable"
            else String.format(Locale.US, "%.1f °C", tempTenths / 10.0)
        )
        addField(container, "Voltage", if (voltage > 0) "$voltage mV" else "Unavailable")
        addField(container, "Technology", intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orUnavailable())
        addField(
            container, "Plugged",
            if (intent == null) "Unavailable" else pluggedLabel(extraInt(BatteryManager.EXTRA_PLUGGED, 0))
        )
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
        addWifiField(container, "linkspeed", "Link Speed")
        addWifiField(container, "frequency", "WiFi Frequency")
        addWifiField(container, "rssi", "Signal Strength (RSSI)")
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
        val dhcpNetmask = dhcp?.netmask ?: 0
        // dhcpInfo.netmask returns 0 on modern Android (seen on device);
        // fall back to the active network's prefix length from LinkProperties.
        val prefix = findIpv4PrefixLength()
        val subnet = if (dhcpNetmask != 0) intToIp(dhcpNetmask) else netmaskFromPrefix(prefix)
        val broadcast = when {
            ipv4 == 0 -> "Unavailable"
            dhcpNetmask != 0 -> intToIp(ipv4 or dhcpNetmask.inv())
            else -> broadcastFromIpv4(intToIp(ipv4), prefix)
        }
        setWifiField("ssid", ssid)
        setWifiField("bssid", info.bssid.orUnavailable())
        setWifiField("ipv4", if (ipv4 == 0) "Unavailable" else intToIp(ipv4))
        setWifiField("ipv6", findIpv6())
        setWifiField("gateway", if (gateway == 0) "Unavailable" else intToIp(gateway))
        setWifiField("subnet", subnet)
        setWifiField("broadcast", broadcast)
        setWifiField("linkspeed", if (info.linkSpeed > 0) "${info.linkSpeed} Mbps" else "Unavailable")
        setWifiField("frequency", if (info.frequency > 0) "${info.frequency} MHz" else "Unavailable")
        setWifiField("rssi", if (info.rssi <= -127) "Unavailable" else "${info.rssi} dBm")
    }

    /** Prefix length of the active network's IPv4 link address, or -1. */
    private fun findIpv4PrefixLength(): Int {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val props = cm.activeNetwork?.let { cm.getLinkProperties(it) } ?: return -1
            for (link in props.linkAddresses) {
                if (link.address is Inet4Address) return link.prefixLength
            }
        } catch (e: Exception) {
            // Locked-down devices can throw; callers fall back to Unavailable.
        }
        return -1
    }

    private fun findIpv6(): String {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            var linkLocal: String? = null
            for (iface in interfaces.filter { it.name.startsWith("wlan") }) {
                for (addr in Collections.list(iface.inetAddresses)) {
                    if (addr is Inet6Address && !addr.isLoopbackAddress) {
                        val text = addr.hostAddress?.substringBefore('%')
                        if (!text.isNullOrEmpty()) {
                            // Prefer a global address over the fe80:: link-local one.
                            if (!addr.isLinkLocalAddress) return text
                            if (linkLocal == null) linkLocal = text
                        }
                    }
                }
            }
            return linkLocal ?: "Unavailable"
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
        addField(container, "Model Name", cpu["modelName"] ?: "Unavailable")
        addField(container, "Kernel Architecture", cpu["kernelArchitecture"] ?: "Unavailable")
        addField(container, "BogoMIPS", cpu["bogoMips"] ?: "Unavailable")
        addField(
            container, "Per-Core Max Frequencies",
            perCoreFrequencies(
                cpu["totalCores"]?.toIntOrNull() ?: cpu["availableCores"]?.toIntOrNull() ?: 0
            )
        )
    }

    /** cpuN cpuinfo_max_freq per core (big.LITTLE clusters differ). */
    private fun perCoreFrequencies(cores: Int): String {
        if (cores <= 0) return "Unavailable"
        return (0 until cores).joinToString("\n") { i ->
            val mhz = try {
                File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() / 1000
            } catch (e: Exception) {
                null
            }
            if (mhz != null) "cpu$i: ${mhz} MHz" else "cpu$i: Unavailable"
        }
    }

    // ------------------------------------------------------------------
    // Sensors — SensorManager enumeration. No permission required.
    // ------------------------------------------------------------------

    private fun addSensorsSection(container: LinearLayout) {
        val sensors = (getSystemService(Context.SENSOR_SERVICE) as SensorManager)
            .getSensorList(Sensor.TYPE_ALL)
        addSection(container, "Sensors")
        addField(container, "Sensor Count", sensors.size.toString())
        addField(
            container, "Sensors",
            if (sensors.isEmpty()) "Unavailable"
            else sensors.joinToString("\n") { s -> "${s.name.trim()} (${s.vendor.trim()}) [${sensorTypeLabel(s.type)}]" }
        )
    }

    // ------------------------------------------------------------------
    // Camera — CameraManager characteristics enumeration. Listing cameras
    // and reading characteristics needs no CAMERA permission (only opening
    // a camera does); each camera degrades to Unavailable on failure.
    // ------------------------------------------------------------------

    private fun addCameraSection(container: LinearLayout) {
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val ids = try {
            cm.cameraIdList.toList()
        } catch (e: Exception) {
            emptyList()
        }
        addSection(container, "Camera")
        addField(container, "Camera Count", ids.size.toString())
        addField(
            container, "Cameras",
            if (ids.isEmpty()) "Unavailable" else ids.joinToString("\n") { id -> cameraLine(cm, id) }
        )
    }

    private fun cameraLine(cm: CameraManager, id: String): String {
        return try {
            val chars = cm.getCameraCharacteristics(id)
            val parts = mutableListOf(
                cameraFacingLabel(chars.get(CameraCharacteristics.LENS_FACING) ?: -1)
            )
            chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)?.let { size ->
                parts += String.format(Locale.US, "%.1f MP", size.width * size.height / 1_000_000.0)
            }
            chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.firstOrNull()?.let { focal ->
                    parts += String.format(Locale.US, "%.1f mm", focal.toDouble())
                }
            if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) parts += "flash"
            "#$id: ${parts.joinToString(", ")}"
        } catch (e: Exception) {
            "#$id: Unavailable"
        }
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

        try {
            val cpuInfoText = File("/proc/cpuinfo").readText()
            info["modelName"] = cpuInfoValue(cpuInfoText, "model name")
            info["kernelArchitecture"] = cpuInfoValue(cpuInfoText, "CPU architecture")
            info["bogoMips"] = cpuInfoValue(cpuInfoText, "BogoMIPS")
        } catch (e: Exception) {
            info["modelName"] = "Unavailable"
            info["kernelArchitecture"] = "Unavailable"
            info["bogoMips"] = "Unavailable"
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

internal fun batteryStatusLabel(status: Int): String = when (status) {
    BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
    BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
    BatteryManager.BATTERY_STATUS_FULL -> "full"
    BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "connectedNotCharging"
    else -> "unknown"
}

internal fun batteryHealthLabel(health: Int): String = when (health) {
    BatteryManager.BATTERY_HEALTH_GOOD -> "good"
    BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
    BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
    BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over voltage"
    BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "unspecified failure"
    BatteryManager.BATTERY_HEALTH_COLD -> "cold"
    else -> "unknown"
}

internal fun pluggedLabel(plugged: Int): String {
    val parts = mutableListOf<String>()
    if (plugged and BatteryManager.BATTERY_PLUGGED_AC != 0) parts += "AC"
    if (plugged and BatteryManager.BATTERY_PLUGGED_USB != 0) parts += "USB"
    if (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0) parts += "Wireless"
    if (plugged and BatteryManager.BATTERY_PLUGGED_DOCK != 0) parts += "Dock"
    return if (parts.isEmpty()) "Not plugged" else parts.joinToString(", ")
}

/** Milliseconds → "01:01:01", or "1d 01:01:01" past a day. Negatives clamp to 0. */
internal fun formatUptime(millis: Long): String {
    var totalSeconds = millis.coerceAtLeast(0) / 1000
    val days = totalSeconds / 86400
    totalSeconds %= 86400
    val clock = String.format(
        Locale.US, "%02d:%02d:%02d",
        totalSeconds / 3600, (totalSeconds % 3600) / 60, totalSeconds % 60
    )
    return if (days > 0) "${days}d $clock" else clock
}

/** Packed OpenGL ES version int (major in high 16 bits) → "3.2"; 0 → Unavailable. */
internal fun glEsVersionString(version: Int): String =
    if (version == 0) "Unavailable" else "${version shr 16}.${version and 0xFFFF}"

internal fun cameraFacingLabel(facing: Int): String = when (facing) {
    CameraCharacteristics.LENS_FACING_FRONT -> "Front"
    CameraCharacteristics.LENS_FACING_BACK -> "Back"
    CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
    else -> "Unknown"
}

internal fun sensorTypeLabel(type: Int): String = when (type) {
    Sensor.TYPE_ACCELEROMETER -> "accelerometer"
    Sensor.TYPE_MAGNETIC_FIELD -> "magnetic field"
    Sensor.TYPE_ORIENTATION -> "orientation"
    Sensor.TYPE_GYROSCOPE -> "gyroscope"
    Sensor.TYPE_LIGHT -> "light"
    Sensor.TYPE_PRESSURE -> "pressure"
    Sensor.TYPE_PROXIMITY -> "proximity"
    Sensor.TYPE_GRAVITY -> "gravity"
    Sensor.TYPE_LINEAR_ACCELERATION -> "linear acceleration"
    Sensor.TYPE_ROTATION_VECTOR -> "rotation vector"
    Sensor.TYPE_RELATIVE_HUMIDITY -> "humidity"
    Sensor.TYPE_AMBIENT_TEMPERATURE -> "ambient temperature"
    Sensor.TYPE_STEP_COUNTER -> "step counter"
    Sensor.TYPE_STEP_DETECTOR -> "step detector"
    Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> "gyroscope (uncalibrated)"
    Sensor.TYPE_GAME_ROTATION_VECTOR -> "game rotation vector"
    Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> "magnetic field (uncalibrated)"
    Sensor.TYPE_ACCELEROMETER_UNCALIBRATED -> "accelerometer (uncalibrated)"
    else -> "type $type"
}

/** /proc/meminfo text → key → value (first numeric token; values are kB). */
internal fun parseMemInfo(text: String): Map<String, Long> {
    val result = mutableMapOf<String, Long>()
    for (line in text.lineSequence()) {
        if (!line.contains(":")) continue
        val key = line.substringBefore(":").trim()
        val value = line.substringAfter(":").trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull()
        if (key.isNotEmpty() && value != null) result[key] = value
    }
    return result
}

/** First /proc/cpuinfo line starting with [prefix] → text after the colon. */
internal fun cpuInfoValue(cpuInfoText: String, prefix: String): String {
    val line = cpuInfoText.lineSequence().firstOrNull { it.startsWith(prefix) } ?: return "Unavailable"
    return line.substringAfter(":").trim().ifEmpty { "Unavailable" }
}

/** CIDR prefix length → dotted netmask; out-of-range → "Unavailable". */
internal fun netmaskFromPrefix(prefix: Int): String {
    if (prefix !in 0..32) return "Unavailable"
    return (0..3).joinToString(".") { octet ->
        val bits = (prefix - octet * 8).coerceIn(0, 8)
        (256 - (1 shl (8 - bits))).toString()
    }
}

/** IPv4 + CIDR prefix → broadcast (all host bits set); invalid input → "Unavailable". */
internal fun broadcastFromIpv4(ip: String, prefix: Int): String {
    if (prefix !in 0..32) return "Unavailable"
    val parts = ip.split(".")
    if (parts.size != 4) return "Unavailable"
    val octets = parts.map { it.toIntOrNull() } 
    if (octets.any { it == null || it !in 0..255 }) return "Unavailable"
    return octets.mapIndexed { i, octet ->
        val networkBits = (prefix - i * 8).coerceIn(0, 8)
        val hostMask = if (networkBits == 8) 0 else (1 shl (8 - networkBits)) - 1
        (octet!! or hostMask).toString()
    }.joinToString(".")
}

/** 120.00001f → "120 Hz"; 59.94f → "59.9 Hz"; non-positive/NaN → "Unavailable". */
internal fun formatRefreshRate(rate: Float): String {
    if (rate.isNaN() || rate <= 0f) return "Unavailable"
    val oneDecimal = String.format(Locale.US, "%.1f", rate)
    return (if (oneDecimal.endsWith(".0")) oneDecimal.dropLast(2) else oneDecimal) + " Hz"
}

/** Distinct rates (compared at 0.1 Hz precision), ascending, e.g. "60 Hz, 120 Hz". */
internal fun formatRefreshRates(rates: FloatArray): String {
    val tenths = rates.filter { it > 0f && !it.isNaN() }
        .map { (it * 10).roundToInt() }
        .distinct().sorted()
    if (tenths.isEmpty()) return "Unavailable"
    return tenths.joinToString(", ") { formatRefreshRate(it / 10f) }
}
