package com.ni6hant.systeminfo

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.provider.Settings
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellIdentityNr
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Menu
import android.view.View
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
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
        private const val REQUEST_PHONE = 2
        private const val MENU_EXPAND_ALL = 101
        private const val MENU_COLLAPSE_ALL = 102
        private const val MENU_SETTINGS = 103
        private const val MENU_EXPORT = 104
        private const val MENU_EXPORT_MD = 201
        private const val MENU_EXPORT_XML = 202
        private const val MENU_EXPORT_TXT = 203
        private const val MENU_EXPORT_CSV = 204
        private const val MENU_EXPORT_PDF = 205
    }

    private data class Section(val title: String, val header: TextView, val body: LinearLayout)

    // Collapsible sections in display order (all collapsed by default).
    private val sections = mutableListOf<Section>()

    // Always-visible Summary box: dynamic fields keyed for timer refresh.
    private val summaryViews = mutableMapOf<String, Pair<String, TextView>>()
    private var summaryBody: LinearLayout? = null

    // Summary capacity bars (RAM / Swap / Storage), refreshed by the timer.
    private data class CapacityBar(
        val label: String,
        val valueView: TextView,
        val fill: View,
        val spacer: View
    )

    private var ramBar: CapacityBar? = null
    private var swapBar: CapacityBar? = null
    private var storageBar: CapacityBar? = null

    // Dynamic-value views re-checked on the settings refresh timer.
    private val batteryViews = mutableMapOf<String, Pair<String, TextView>>()
    private var uptimeView: TextView? = null
    private var connectionTypeView: TextView? = null
    private var refreshMinutes = 1
    private val refreshHandler = Handler(Looper.getMainLooper())
    private val refreshRunnable = object : Runnable {
        override fun run() {
            refreshDynamicValues()
            refreshHandler.postDelayed(this, refreshMinutes.coerceIn(1, 10) * 60_000L)
        }
    }

    // Cellular detail views (READ_PHONE_STATE-gated), refreshed on grant.
    private val cellularFields = mutableMapOf<String, Pair<String, TextView>>()
    private var phoneGrantButton: TextView? = null

    // Settings (theme / keep-running / refresh interval), see showSettings().
    private lateinit var prefs: SharedPreferences
    private var keepRunningInBackground = false

    // Live sensor rows (Sensor Data section, all off by default).
    private class SensorRow(val sensor: Sensor, val valueView: TextView, val button: TextView) {
        var listening = false
        var listener: SensorEventListener? = null
        var stopRunnable: Runnable? = null
    }

    private val sensorRows = mutableListOf<SensorRow>()
    private val sensorHandler = Handler(Looper.getMainLooper())

    // Set while launching a sibling Activity (Installed Apps) so that
    // onUserLeaveHint does not finish MainActivity behind it.
    private var suppressLeaveFinish = false

    // True while a system permission dialog is showing: onUserLeaveHint fires
    // for it and must not finish the app (bug: granting closed the app).
    private var permissionRequestInFlight = false

    // Wi-Fi detail views awaiting a location-permission decision,
    // keyed ssid/bssid/ipv4/ipv6/gateway/subnet/broadcast.
    private val wifiFields = mutableMapOf<String, Pair<String, TextView>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("settings", MODE_PRIVATE)
        keepRunningInBackground = prefs.getBoolean("keep_running", false)
        refreshMinutes = prefs.getInt("refresh_minutes", 1).coerceIn(1, 10)
        val themeRes = themeResFor(
            prefs.getString("theme", null),
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        )
        setTheme(themeRes)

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
        if (Build.VERSION.SDK_INT >= 30) {
            // Platform Light theme leaves status icons white-on-white;
            // request dark icons when the resolved theme is light. Must run
            // after setContentView: insetsController is null before the
            // decor view exists (crash seen on device).
            val appearance = if (themeRes == android.R.style.Theme_Material_Light) {
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            } else {
                0
            }
            val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(appearance, mask)
        }

        addSummarySection(container)
        addDeviceSection(container)
        addDisplaySection(container)
        addBatterySection(container)
        addNetworkSection(container)
        addCellularSection(container)
        addCpuSection(container)
        addSensorsSection(container)
        addSensorDataSection(container)
        addCameraSection(container)
        addInstalledAppsSection(container)
        refreshHandler.postDelayed(refreshRunnable, refreshMinutes.coerceIn(1, 10) * 60_000L)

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
            permissionRequestInFlight = true
            requestPermissions(permissions.toTypedArray(), REQUEST_LOCATION)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        permissionRequestInFlight = false
        when (requestCode) {
            REQUEST_LOCATION -> refreshWifiFields()
            REQUEST_PHONE -> refreshCellularFields()
        }
    }

    // ------------------------------------------------------------------
    // UI helpers
    // ------------------------------------------------------------------

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /**
     * Creates a collapsible section: header row (tap title to expand/collapse,
     * Copy button copies the section) + body (GONE by default). Returns body;
     * fields are added to it.
     */
    private fun addSection(container: LinearLayout, title: String): LinearLayout {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val header = TextView(this).apply {
            text = "$title  ▸"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(129, 199, 132))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            isClickable = true
        }
        val section = Section(title, header, body)
        header.setOnClickListener { setSectionExpanded(section, body.visibility != View.VISIBLE) }
        val copyButton = TextView(this).apply {
            text = "Copy"
            textSize = 13f
            setPadding(dp(12), dp(4), dp(12), dp(4))
            isClickable = true
            setOnClickListener { copySection(section.title, body) }
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(24), 0, dp(8))
            addView(header)
            addView(copyButton)
        }
        sections += section
        container.addView(headerRow)
        container.addView(body)
        return body
    }

    private fun setSectionExpanded(section: Section, expanded: Boolean) {
        section.body.visibility = if (expanded) View.VISIBLE else View.GONE
        section.header.text = if (expanded) "${section.title}  ▾" else "${section.title}  ▸"
    }

    private fun setAllSectionsExpanded(expanded: Boolean) {
        sections.forEach { setSectionExpanded(it, expanded) }
    }

    /** Every untagged, non-blank TextView text under [root], in view order. */
    private fun collectBodyTexts(root: View, out: MutableList<String> = mutableListOf()): MutableList<String> {
        if (root is TextView && root.tag != "btn" && !root.text.isNullOrEmpty()) out += root.text.toString()
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) collectBodyTexts(root.getChildAt(i), out)
        }
        return out
    }

    private fun copySection(title: String, body: View) {
        val text = collectBodyTexts(body).joinToString("\n")
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("$title section", text))
        Toast.makeText(this, "Copied $title section", Toast.LENGTH_SHORT).show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_EXPAND_ALL, 0, "Expand All")
            .setOnMenuItemClickListener { setAllSectionsExpanded(true); true }
        menu.add(0, MENU_COLLAPSE_ALL, 0, "Collapse All")
            .setOnMenuItemClickListener { setAllSectionsExpanded(false); true }
        menu.add(0, MENU_SETTINGS, 0, "Settings")
            .setOnMenuItemClickListener { showSettings(); true }
        val exportMenu = menu.addSubMenu(0, MENU_EXPORT, 0, "Export as…")
        exportMenu.add(0, MENU_EXPORT_MD, 0, "Markdown (.md)")
            .setOnMenuItemClickListener { exportAll(ExportFormat.MD); true }
        exportMenu.add(0, MENU_EXPORT_XML, 0, "XML (.xml)")
            .setOnMenuItemClickListener { exportAll(ExportFormat.XML); true }
        exportMenu.add(0, MENU_EXPORT_TXT, 0, "Text (.txt)")
            .setOnMenuItemClickListener { exportAll(ExportFormat.TXT); true }
        exportMenu.add(0, MENU_EXPORT_CSV, 0, "CSV (.csv)")
            .setOnMenuItemClickListener { exportAll(ExportFormat.CSV); true }
        exportMenu.add(0, MENU_EXPORT_PDF, 0, "PDF (.pdf)")
            .setOnMenuItemClickListener { exportAll(ExportFormat.PDF); true }
        return true
    }

    // ------------------------------------------------------------------
    // Settings — theme (system/dark/light), keep-running, refresh interval
    // (1–10 minutes). Persisted in SharedPreferences "settings".
    // ------------------------------------------------------------------

    private fun showSettings() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(16)
            setPadding(pad, pad, pad, pad)
        }
        layout.addView(TextView(this).apply {
            text = "Theme"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
        })
        val themeGroup = RadioGroup(this)
        val themeButtons = listOf("system" to "System default", "dark" to "Dark", "light" to "Light")
            .map { (value, label) ->
                RadioButton(this).apply {
                    text = label
                    tag = value
                }.also { themeGroup.addView(it) }
            }
        val currentTheme = prefs.getString("theme", "system") ?: "system"
        themeButtons.firstOrNull { it.tag == currentTheme }?.isChecked = true
        layout.addView(themeGroup)

        layout.addView(TextView(this).apply {
            text = "Re-check dynamic values every"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(16), 0, 0)
        })
        val intervalGroup = RadioGroup(this)
        val intervalButtons = (1..10).map { mins ->
            RadioButton(this).apply {
                text = if (mins == 1) "Every 1 minute (default)" else "Every $mins minutes"
                tag = mins
            }.also { intervalGroup.addView(it) }
        }
        intervalButtons.firstOrNull { it.tag == refreshMinutes }?.isChecked = true
        layout.addView(intervalGroup)

        val keepCheck = CheckBox(this).apply {
            text = "Keep running in background (sensor data keeps reporting)"
            isChecked = keepRunningInBackground
            setPadding(0, dp(12), 0, 0)
        }
        layout.addView(keepCheck)
        layout.addView(TextView(this).apply {
            text = "⚠ Warning: keeping the app running in the background will " +
                "increase battery usage by a lot, especially with live sensors on."
            textSize = 13f
            setTextColor(Color.rgb(230, 81, 0))
            setPadding(dp(4), dp(4), 0, 0)
        })

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                fun applySettings() {
                    val newTheme = themeButtons.firstOrNull { it.isChecked }?.tag as? String ?: "system"
                    val newInterval = intervalButtons.firstOrNull { it.isChecked }?.tag as? Int ?: refreshMinutes
                    keepRunningInBackground = keepCheck.isChecked
                    val themeChanged = newTheme != currentTheme
                    prefs.edit()
                        .putString("theme", newTheme)
                        .putBoolean("keep_running", keepRunningInBackground)
                        .putInt("refresh_minutes", newInterval)
                        .apply()
                    refreshMinutes = newInterval.coerceIn(1, 10)
                    refreshHandler.removeCallbacks(refreshRunnable)
                    refreshHandler.postDelayed(refreshRunnable, refreshMinutes * 60_000L)
                    if (themeChanged) recreate()
                }
                if (keepCheck.isChecked && !keepRunningInBackground) {
                    AlertDialog.Builder(this)
                        .setTitle("Warning")
                        .setMessage(
                            "Keeping System Info running in the background will increase " +
                                "battery usage by a lot, especially while live sensors are on. Continue?"
                        )
                        .setPositiveButton("Continue") { _, _ -> applySettings() }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else {
                    applySettings()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------
    // Dynamic refresh timer — battery, network, cellular, uptime and the
    // dynamic Summary fields are re-read every refreshMinutes (1–10).
    // Static Build/display/CPU/sensor-inventory fields are launch snapshots.
    // ------------------------------------------------------------------

    private fun refreshDynamicValues() {
        // Each refresh is isolated: one failing source must not crash the tick.
        runCatching { refreshBatteryFields() }
        runCatching { refreshConnectionType() }
        runCatching { refreshWifiFields() }
        runCatching { refreshCellularFields() }
        runCatching { refreshSummaryDynamic() }
        runCatching {
            uptimeView?.text = formatLabelValue("Uptime", formatUptime(SystemClock.uptimeMillis()))
        }
    }

    private fun refreshConnectionType() {
        val view = connectionTypeView ?: return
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
        view.text = formatLabelValue(
            "Connection Type",
            if (caps == null) "none" else transports.joinToString(", ").ifEmpty { "unknown" }
        )
    }

    private fun refreshSummaryDynamic() {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memory = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memory)
            updateCapacityBar(ramBar, memory.totalMem - memory.availMem, memory.totalMem)
            val stat = StatFs(Environment.getDataDirectory().path)
            updateCapacityBar(storageBar, stat.totalBytes - stat.availableBytes, stat.totalBytes)
            val memInfoNow = try {
                parseMemInfo(File("/proc/meminfo").readText())
            } catch (e: Exception) {
                emptyMap()
            }
            val swapTotalNow = memInfoNow["SwapTotal"]?.let { it * 1024 } ?: 0L
            val swapFreeNow = memInfoNow["SwapFree"]?.let { it * 1024 } ?: 0L
            updateCapacityBar(swapBar, swapTotalNow - swapFreeNow, swapTotalNow)
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            setSummaryField(
                "batteryHealth",
                if (intent == null) "Unknown"
                else batteryHealthLabel(intent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1))
            )
            val display = (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                .getDisplay(Display.DEFAULT_DISPLAY)
            setSummaryField("refresh", refreshSummaryValue(display))
        } catch (e: Exception) {
            // Dynamic refresh must never crash the UI; stale values remain.
        }
    }

    // ------------------------------------------------------------------
    // Export — all currently-collected fields (Summary + every section,
    // reflecting collapsed/expanded UI state for System Features and
    // sensor rows) to Markdown / XML / TXT / CSV / PDF in
    // Downloads/SystemInfoExports (MediaStore on API 29+).
    // ------------------------------------------------------------------

    private enum class ExportFormat(val ext: String, val mime: String) {
        MD("md", "text/markdown"),
        XML("xml", "application/xml"),
        TXT("txt", "text/plain"),
        CSV("csv", "text/csv"),
        PDF("pdf", "application/pdf")
    }

    private fun exportSections(): List<Pair<String, LinearLayout>> {
        val result = mutableListOf<Pair<String, LinearLayout>>()
        summaryBody?.let { result += "Summary" to it }
        sections.forEach { result += it.title to it.body }
        return result
    }

    private fun exportFields(body: View): List<Pair<String, String>> {
        return collectBodyTexts(body).map { line ->
            val idx = line.indexOf(": ")
            if (idx > 0) line.substring(0, idx) to line.substring(idx + 2) else line to ""
        }
    }

    private fun exportAll(format: ExportFormat) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "system-info_$stamp.${format.ext}"
        val bytes = when (format) {
            ExportFormat.MD -> buildMarkdown().toByteArray(Charsets.UTF_8)
            ExportFormat.XML -> buildXml().toByteArray(Charsets.UTF_8)
            ExportFormat.TXT -> buildTxt().toByteArray(Charsets.UTF_8)
            ExportFormat.CSV -> buildCsv().toByteArray(Charsets.UTF_8)
            ExportFormat.PDF -> buildPdf()
        }
        val (ok, msg) = saveBytesToDownloads(this, fileName, format.mime, bytes)
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun buildTxt(): String = buildString {
        for ((title, body) in exportSections()) {
            append("# ").append(title).append("\n")
            for ((label, value) in exportFields(body)) {
                append(label).append(": ").append(value).append("\n")
            }
            append("\n")
        }
    }

    private fun buildMarkdown(): String = buildString {
        append("# System Info Export\n")
        for ((title, body) in exportSections()) {
            append("\n## ").append(title).append("\n\n")
            for ((label, value) in exportFields(body)) {
                append("- **").append(label).append(":** ")
                    .append(value.replace("\n", "\n  ").replace("|", "\\|"))
                    .append("\n")
            }
        }
    }

    private fun buildXml(): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<system-info>\n")
        for ((title, body) in exportSections()) {
            append("  <section name=\"").append(escapeXml(title, true)).append("\">\n")
            for ((label, value) in exportFields(body)) {
                append("    <field label=\"").append(escapeXml(label, true)).append("\">")
                    .append(escapeXml(value, false)).append("</field>\n")
            }
            append("  </section>\n")
        }
        append("</system-info>\n")
    }

    private fun buildCsv(): String = buildString {
        append("section,label,value\n")
        for ((title, body) in exportSections()) {
            for ((label, value) in exportFields(body)) {
                append(csvCell(title)).append(",")
                    .append(csvCell(label)).append(",")
                    .append(csvCell(value)).append("\n")
            }
        }
    }

    private fun buildPdf(): ByteArray {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 36f
        val maxWidth = pageWidth - 2 * margin
        val normal = Paint().apply {
            textSize = 10f
            isAntiAlias = true
        }
        val bold = Paint(normal).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 12f
        }

        val lines = mutableListOf<Pair<String, Boolean>>()
        lines += "System Info Export" to true
        for ((title, body) in exportSections()) {
            lines += "" to false
            lines += title to true
            for ((label, value) in exportFields(body)) {
                lines += formatLabelValue(label, value).split("\n").map { it to false }
            }
        }

        var pageNum = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = margin + 12f
        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNum++
            val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
            page = doc.startPage(info)
            canvas = page!!.canvas
            y = margin + 12f
        }
        newPage()
        for ((line, isHeader) in lines) {
            val paint = if (isHeader) bold else normal
            val lineHeight = paint.textSize + 4f
            var rest = line
            while (true) {
                if (y + lineHeight > pageHeight - margin) newPage()
                if (rest.isEmpty()) {
                    y += lineHeight
                    break
                }
                val count = paint.breakText(rest, true, maxWidth, null)
                canvas?.drawText(rest.substring(0, count), margin, y, paint)
                y += lineHeight
                if (count >= rest.length) break
                rest = rest.substring(count)
            }
        }
        page?.let { doc.finishPage(it) }
        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    /** "Label: value" with the label bold+green and the value in default colour. */
    private fun formatLabelValue(label: String, value: String): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        val labelPart = "$label: "
        sb.append(labelPart)
        sb.setSpan(StyleSpan(Typeface.BOLD), 0, labelPart.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(
            ForegroundColorSpan(Color.rgb(129, 199, 132)),
            0, labelPart.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        sb.append(value)
        return sb
    }

    private fun addField(container: LinearLayout, label: String, value: String): TextView {
        val view = TextView(this).apply {
            text = formatLabelValue(label, value)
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
        wifiFields[key]?.let { (label, view) -> view.text = formatLabelValue(label, value) }
    }

    private fun setAllWifiFields(value: String) {
        wifiFields.keys.forEach { setWifiField(it, value) }
    }

    // ------------------------------------------------------------------
    // Summary — always-visible box with the headline specs (not collapsible).
    // Dynamic values (available RAM, disk free, battery health, refresh rate)
    // are registered in summaryViews and refreshed by the settings timer.
    // ------------------------------------------------------------------

    private fun addSummaryField(key: String, label: String, value: String): TextView {
        val view = addField(summaryBody!!, label, value)
        summaryViews[key] = label to view
        return view
    }

    private fun setSummaryField(key: String, value: String) {
        summaryViews[key]?.let { (label, view) -> view.text = formatLabelValue(label, value) }
    }

    private fun addSummarySection(container: LinearLayout) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        summaryBody = box
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        headerRow.addView(TextView(this).apply {
            text = "Summary"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(129, 199, 132))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(this).apply {
            text = "Copy"
            textSize = 13f
            setPadding(dp(12), dp(4), dp(12), dp(4))
            isClickable = true
            setOnClickListener { copySection("Summary", box) }
        })
        container.addView(headerRow)
        container.addView(box)

        val dm = resources.displayMetrics
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memory)
        val stat = StatFs(Environment.getDataDirectory().path)
        val memInfo = try {
            parseMemInfo(File("/proc/meminfo").readText())
        } catch (e: Exception) {
            emptyMap()
        }
        val display = (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .getDisplay(Display.DEFAULT_DISPLAY)
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val health = if (batteryIntent == null) "Unknown"
            else batteryHealthLabel(batteryIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1))
        val diagonalIn = if (dm.xdpi > 0 && dm.ydpi > 0) {
            val w = dm.widthPixels / dm.xdpi
            val h = dm.heightPixels / dm.ydpi
            kotlin.math.sqrt((w * w + h * h).toDouble())
        } else {
            0.0
        }

        addField(box, "Android Version", Build.VERSION.RELEASE.orUnavailable())
        addField(box, "Brand", Build.BRAND.orUnavailable())
        addField(box, "Model", Build.MODEL.orUnavailable())
        addField(
            box, "Name",
            Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME).orUnavailable()
        )
        ramBar = addCapacityBar(box, "RAM", Color.rgb(76, 175, 80))
        updateCapacityBar(ramBar, memory.totalMem - memory.availMem, memory.totalMem)
        swapBar = addCapacityBar(box, "Swap", Color.rgb(255, 152, 0))
        val swapTotalBytes = memInfo["SwapTotal"]?.let { it * 1024 } ?: 0L
        val swapFreeBytes = memInfo["SwapFree"]?.let { it * 1024 } ?: 0L
        updateCapacityBar(swapBar, swapTotalBytes - swapFreeBytes, swapTotalBytes)
        storageBar = addCapacityBar(box, "Storage", Color.rgb(33, 150, 243))
        updateCapacityBar(storageBar, stat.totalBytes - stat.availableBytes, stat.totalBytes)
        addField(box, "Physical Resolution", "${dm.widthPixels} x ${dm.heightPixels} px")
        addSummaryField("refresh", "Refresh Rate", refreshSummaryValue(display))
        addField(
            box, "HDR Max Luminance",
            if (Build.VERSION.SDK_INT >= 26) {
                display?.hdrCapabilities?.desiredMaxLuminance?.let { "${it.toInt()} nits" } ?: "Unavailable"
            } else {
                "Unavailable"
            }
        )
        addField(
            box, "Screen Diagonal",
            if (diagonalIn > 0) String.format(Locale.US, "%.2f in", diagonalIn) else "Unavailable"
        )
        addSummaryField("batteryHealth", "Battery Health", health)
        addField(box, "Architecture", Build.SUPPORTED_ABIS.orUnavailableJoined())
        addField(box, "Cameras", cameraSummaryValue())
        addField(box, "Gyroscope", sensorAvailable(Sensor.TYPE_GYROSCOPE))
        addField(box, "Proximity Sensor", sensorAvailable(Sensor.TYPE_PROXIMITY))
        addField(box, "Accelerometer", sensorAvailable(Sensor.TYPE_ACCELEROMETER))
        addField(box, "SIM Slots", simSlotsSummary())
        addField(box, "Cellular Tech", cellularTechSummary())
    }

    // Capacity bar: "Label: X used of Y (Z% used · W free)" + coloured fill
    // whose width is the used fraction, on a grey rounded track.
    private fun roundedBarDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(6).toFloat()
        setColor(color)
    }

    private fun addCapacityBar(container: LinearLayout, label: String, color: Int): CapacityBar {
        val valueView = TextView(this).apply {
            text = "$label: …"
            textSize = 14f
            setPadding(0, 0, 0, dp(4))
            setTextIsSelectable(true)
        }
        val fill = View(this).apply { background = roundedBarDrawable(color) }
        val spacer = View(this)
        val barRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBarDrawable(Color.rgb(96, 96, 96))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(12)
            ).apply { bottomMargin = dp(10) }
            fill.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0f)
            spacer.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            addView(fill)
            addView(spacer)
        }
        container.addView(valueView)
        container.addView(barRow)
        return CapacityBar(label, valueView, fill, spacer)
    }

    private fun updateCapacityBar(bar: CapacityBar?, used: Long, total: Long) {
        if (bar == null) return
        if (total <= 0) {
            bar.valueView.text = formatLabelValue(bar.label, "Unavailable")
            (bar.fill.layoutParams as LinearLayout.LayoutParams).weight = 0f
            (bar.spacer.layoutParams as LinearLayout.LayoutParams).weight = 1f
            bar.fill.requestLayout()
            return
        }
        val usedClamped = used.coerceIn(0, total)
        val pct = capacityPercent(usedClamped, total)
        bar.valueView.text = formatLabelValue(
            bar.label,
            "${formatBytes(usedClamped)} used of ${formatBytes(total)} " +
                "($pct% used · ${formatBytes(total - usedClamped)} free)"
        )
        val fraction = usedClamped.toFloat() / total.toFloat()
        (bar.fill.layoutParams as LinearLayout.LayoutParams).weight = fraction
        (bar.spacer.layoutParams as LinearLayout.LayoutParams).weight = (1f - fraction).coerceAtLeast(0f)
        bar.fill.requestLayout()
    }

    private fun refreshSummaryValue(display: Display?): String {
        if (display == null) return "Unavailable"
        val supported = formatRefreshRates(
            display.supportedModes.map { m -> m.refreshRate }.toFloatArray()
        )
        return "${formatRefreshRate(display.refreshRate)} (supported: $supported)"
    }

    private fun sensorAvailable(type: Int): String {
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        return if (sm.getDefaultSensor(type) != null) "Yes" else "No"
    }

    private fun cameraSummaryValue(): String {
        return try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val ids = cm.cameraIdList.toList()
            if (ids.isEmpty()) {
                "None"
            } else {
                ids.joinToString("; ") { id ->
                    try {
                        val chars = cm.getCameraCharacteristics(id)
                        val facing = cameraFacingLabel(chars.get(CameraCharacteristics.LENS_FACING) ?: -1)
                        val mp = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)?.let { size ->
                            String.format(Locale.US, "%.1f MP", size.width * size.height / 1_000_000.0)
                        }
                        "#$id: $facing" + if (mp != null) " $mp" else ""
                    } catch (e: Exception) {
                        "#$id Unavailable"
                    }
                }
            }
        } catch (e: Exception) {
            "Unavailable"
        }
    }

    private fun simSlotsSummary(): String {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val count = try {
            tm.phoneCount
        } catch (e: Exception) {
            return "Unavailable"
        }
        if (count <= 0) return "Unavailable"
        val active = try {
            val sm = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            sm.activeSubscriptionInfoCount
        } catch (e: Exception) {
            null
        }
        val kind = if (count >= 2) "Dual SIM" else "Single SIM"
        return if (active != null) "$kind ($count slots, $active active)" else "$kind ($count slots)"
    }

    private fun cellularTechSummary(): String {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        return try {
            if (Build.VERSION.SDK_INT >= 30) networkTypeLabel(tm.dataNetworkType) else "Unavailable"
        } catch (e: Exception) {
            "Unavailable"
        }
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

        val body = addSection(container, "Device")
        addField(body, "Android Version", Build.VERSION.RELEASE.orUnavailable())
        addField(body, "API Level", Build.VERSION.SDK_INT.toString())
        addField(
            body, "BaseOS",
            if (Build.VERSION.SDK_INT >= 27) Build.VERSION.BASE_OS.orUnavailable() else "Unavailable"
        )
        addField(body, "Board", Build.BOARD.orUnavailable())
        addField(body, "Bootloader", Build.BOOTLOADER.orUnavailable())
        addField(body, "Brand", Build.BRAND.orUnavailable())
        addField(body, "Code Name", Build.VERSION.CODENAME.orUnavailable())
        addField(body, "CPU Architecture", Build.SUPPORTED_ABIS.orUnavailableJoined())
        addField(body, "Device", Build.DEVICE.orUnavailable())
        addField(body, "Display", Build.DISPLAY.orUnavailable())
        addField(body, "Fingerprint", Build.FINGERPRINT.orUnavailable())
        addField(body, "Hardware", Build.HARDWARE.orUnavailable())
        addField(body, "Host", Build.HOST.orUnavailable())
        addField(body, "ID", Build.ID.orUnavailable())
        addField(body, "Incremental", Build.VERSION.INCREMENTAL.orUnavailable())
        addField(body, "Is Low Ram Device", activityManager.isLowRamDevice.toString())
        addField(body, "Is Physical Device?", isPhysicalDevice().toString())
        addField(body, "Manufacturer", Build.MANUFACTURER.orUnavailable())
        addField(body, "Model", Build.MODEL.orUnavailable())
        addField(body, "Product", Build.PRODUCT.orUnavailable())
        addField(
            body, "Name",
            Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME).orUnavailable()
        )
        addField(body, "Supported 32 Bit Abis", Build.SUPPORTED_32_BIT_ABIS.orUnavailableJoined())
        addField(body, "Supported 64 Bit Abis", Build.SUPPORTED_64_BIT_ABIS.orUnavailableJoined())
        addField(body, "Preview SDK", Build.VERSION.PREVIEW_SDK_INT.toString())
        addField(body, "Available RAM Size", formatBytes(memory.availMem))
        addField(body, "Physical RAM Size", formatBytes(memory.totalMem))
        addField(body, "MemAvailable", memInfo["MemAvailable"]?.let { formatBytes(it * 1024) } ?: "Unavailable")
        addField(body, "Swap Total", memInfo["SwapTotal"]?.let { formatBytes(it * 1024) } ?: "Unavailable")
        addField(body, "Swap Free", memInfo["SwapFree"]?.let { formatBytes(it * 1024) } ?: "Unavailable")
        addField(body, "Security Patch", Build.VERSION.SECURITY_PATCH.orUnavailable())
        addField(body, "Free Disk Size", formatBytes(stat.availableBytes))
        addField(body, "Total Disk Size", formatBytes(stat.totalBytes))
        run {
            // Internal collapse: 100+ noisy feature strings stay folded
            // behind a count line until tapped.
            val fullText = if (features.isNullOrEmpty()) null else features.joinToString("\n")
            val featuresView = if (fullText == null) {
                addField(body, "System Features", "Unavailable")
            } else {
                addField(body, "System Features", "${features!!.size} items — tap to show")
            }
            if (fullText != null) {
                var expanded = false
                // Selectable text swallows taps (cursor placement); disable it
                // on this row so the click toggle actually fires.
                featuresView.setTextIsSelectable(false)
                featuresView.isClickable = true
                featuresView.setOnClickListener {
                    expanded = !expanded
                    featuresView.text = if (expanded) {
                        formatLabelValue(
                            "System Features",
                            "${features!!.size} items — tap to hide\n$fullText"
                        )
                    } else {
                        formatLabelValue(
                            "System Features",
                            "${features!!.size} items — tap to show"
                        )
                    }
                }
            }
        }
        addField(body, "Tags", Build.TAGS.orUnavailable())
        addField(body, "Type", Build.TYPE.orUnavailable())
        addField(body, "Kernel Version", System.getProperty("os.version").orUnavailable())
        addField(
            body, "Build Time",
            if (Build.TIME > 0) SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(Build.TIME)) else "Unavailable"
        )
        addField(body, "Build User", Build.USER.orUnavailable())
        addField(
            body, "VM Runtime",
            listOfNotNull(System.getProperty("java.vm.name"), System.getProperty("java.vm.version"))
                .joinToString(" ").ifEmpty { "Unavailable" }
        )
        uptimeView = addField(body, "Uptime", formatUptime(SystemClock.uptimeMillis()))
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
        val body = addSection(container, "Display")
        addField(
            body, "Logical Resolution",
            "${(dm.widthPixels / dm.density).roundToInt()} x ${(dm.heightPixels / dm.density).roundToInt()} dp"
        )
        addField(body, "Physical Resolution", "${dm.widthPixels} x ${dm.heightPixels} px")
        addField(body, "Pixel Ratio", String.format(Locale.US, "%.2f", dm.density) + "x")
        addField(body, "Density", "${densityBucket(dm.densityDpi)} (${dm.densityDpi} dpi)")
        addField(body, "Status Bar Height", dimenDp("status_bar_height"))
        addField(body, "Bottom Inset", dimenDp("navigation_bar_height"))
        addField(
            body, "Orientation",
            when (cfg.orientation) {
                Configuration.ORIENTATION_LANDSCAPE -> "Landscape"
                Configuration.ORIENTATION_PORTRAIT -> "Portrait"
                else -> "Undefined"
            }
        )
        addField(body, "Text Scale Factor", String.format(Locale.US, "%.2f", cfg.fontScale))
        addField(body, "Display Name", display?.name.orUnavailable())
        addField(body, "Refresh Rate", display?.let { formatRefreshRate(it.refreshRate) } ?: "Unavailable")
        addField(
            body, "Supported Refresh Rates",
            display?.let { formatRefreshRates(it.supportedModes.map { m -> m.refreshRate }.toFloatArray()) }
                ?: "Unavailable"
        )
        addField(
            body, "HDR Supported",
            if (Build.VERSION.SDK_INT >= 26) {
                display?.hdrCapabilities?.supportedHdrTypes?.isNotEmpty()?.toString() ?: "Unavailable"
            } else {
                "Unavailable"
            }
        )
        addField(
            body, "HDR Max Luminance",
            if (Build.VERSION.SDK_INT >= 26) {
                display?.hdrCapabilities?.desiredMaxLuminance?.let { "${it.toInt()} nits" } ?: "Unavailable"
            } else {
                "Unavailable"
            }
        )
        addField(
            body, "Screen Diagonal",
            if (diagonalIn > 0) String.format(Locale.US, "%.2f in", diagonalIn) else "Unavailable"
        )
        addField(
            body, "OpenGL ES Version",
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
        val body = addSection(container, "Battery")
        fun register(key: String, label: String) {
            val view = addField(body, label, "…")
            batteryViews[key] = label to view
        }
        register("level", "Level")
        register("state", "State")
        register("health", "Health")
        register("temperature", "Temperature")
        register("voltage", "Voltage")
        register("technology", "Technology")
        register("plugged", "Plugged")
        refreshBatteryFields()
    }

    private fun setBatteryField(key: String, value: String) {
        batteryViews[key]?.let { (label, view) -> view.text = formatLabelValue(label, value) }
    }

    private fun refreshBatteryFields() {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        fun extraInt(name: String, default: Int): Int = intent?.getIntExtra(name, default) ?: default
        val level = extraInt(BatteryManager.EXTRA_LEVEL, -1)
        val scale = extraInt(BatteryManager.EXTRA_SCALE, -1)
        val tempTenths = extraInt(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val voltage = extraInt(BatteryManager.EXTRA_VOLTAGE, -1)
        setBatteryField(
            "level",
            if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "Unknown"
        )
        setBatteryField("state", batteryStatusLabel(extraInt(BatteryManager.EXTRA_STATUS, -1)))
        setBatteryField(
            "health",
            if (intent == null) "Unknown" else batteryHealthLabel(extraInt(BatteryManager.EXTRA_HEALTH, -1))
        )
        setBatteryField(
            "temperature",
            if (tempTenths == Int.MIN_VALUE) "Unavailable"
            else String.format(Locale.US, "%.1f °C", tempTenths / 10.0)
        )
        setBatteryField("voltage", if (voltage > 0) "$voltage mV" else "Unavailable")
        setBatteryField(
            "technology",
            intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orUnavailable()
        )
        setBatteryField(
            "plugged",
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
        val body = addSection(container, "Network")
        connectionTypeView = addField(
            body, "Connection Type",
            if (caps == null) "none" else transports.joinToString(", ").ifEmpty { "unknown" }
        )
        addWifiField(body, "ssid", "WiFi Name (SSID)")
        addWifiField(body, "bssid", "WiFi BSSID")
        addWifiField(body, "ipv4", "IPv4 Address")
        addWifiField(body, "ipv6", "IPv6 Address")
        addWifiField(body, "gateway", "Gateway")
        addWifiField(body, "subnet", "Subnet Mask")
        addWifiField(body, "broadcast", "Wifi Broadcast")
        addWifiField(body, "linkspeed", "Link Speed")
        addWifiField(body, "frequency", "WiFi Frequency")
        addWifiField(body, "rssi", "Signal Strength (RSSI)")
        refreshWifiFields()
    }

    // ------------------------------------------------------------------
    // Cellular — TelephonyManager SIM/radio details. Two fields are
    // permissionless (feature presence); the rest need READ_PHONE_STATE,
    // requested only from this section's grant button. Every gated getter
    // is individually guarded: without the grant (or on locked-down ROMs)
    // fields degrade to "Phone permission denied" / "Unavailable", never
    // a crash. No identifier APIs (IMEI/serial/number) are ever called.
    // ------------------------------------------------------------------

    private fun addCellularField(container: LinearLayout, key: String, label: String) {
        val view = addField(container, label, "…")
        cellularFields[key] = label to view
    }

    private fun setCellularField(key: String, value: String) {
        cellularFields[key]?.let { (label, view) -> view.text = formatLabelValue(label, value) }
    }

    private fun addCellularSection(container: LinearLayout) {
        val body = addSection(container, "Cellular")
        val telephonyFeatures = packageManager.systemAvailableFeatures
            ?.mapNotNull { it.name }
            ?.filter { it.startsWith("android.hardware.telephony") }
            ?.sorted()
        addField(
            body, "Telephony Available",
            if (packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) "Yes" else "No"
        )
        addField(
            body, "Telephony Features",
            if (telephonyFeatures.isNullOrEmpty()) "Unavailable" else telephonyFeatures.joinToString(", ")
        )
        addCellularField(body, "phoneCount", "Phone Count (SIM Slots)")
        addCellularField(body, "activeSubs", "Active Subscriptions")
        addCellularField(body, "simStates", "SIM States")
        addCellularField(body, "operator", "Network Operator")
        addCellularField(body, "countryIso", "Network Country (ISO)")
        addCellularField(body, "phoneType", "Phone Type")
        addCellularField(body, "dataNetwork", "Data Network Technology")
        addCellularField(body, "voiceNetwork", "Voice Network Technology")
        addCellularField(body, "roaming", "Roaming")
        addCellularField(body, "servingBand", "Serving Cell Band")

        phoneGrantButton = TextView(this).apply {
            text = "Grant phone permission for radio details"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(129, 199, 132))
            setPadding(0, dp(8), 0, dp(6))
            isClickable = true
            setOnClickListener {
                permissionRequestInFlight = true
                requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQUEST_PHONE)
            }
        }
        body.addView(phoneGrantButton)
        refreshCellularFields()
    }

    private fun refreshCellularFields() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            cellularFields.keys.forEach { setCellularField(it, "Phone permission denied") }
            phoneGrantButton?.visibility = View.VISIBLE
            return
        }
        phoneGrantButton?.visibility = View.GONE
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        fun safe(block: () -> String): String = try {
            block()
        } catch (e: Exception) {
            "Unavailable"
        }
        setCellularField("phoneCount", safe { tm.phoneCount.toString() })
        setCellularField("activeSubs", safe {
            val sm = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            sm.activeSubscriptionInfoCount.toString()
        })
        setCellularField("simStates", safe {
            val count = try {
                tm.phoneCount
            } catch (e: Exception) {
                1
            }
            if (count <= 0) {
                "Unavailable"
            } else {
                (0 until count).joinToString(", ") { slot ->
                    val state = try {
                        tm.getSimState(slot)
                    } catch (e: Exception) {
                        -1
                    }
                    "SIM${slot + 1}: ${simStateLabel(state)}"
                }
            }
        })
        setCellularField("operator", safe { tm.networkOperatorName.orUnavailable() })
        setCellularField("countryIso", safe { tm.networkCountryIso.orUnavailable() })
        setCellularField("phoneType", safe { phoneTypeLabel(tm.phoneType) })
        setCellularField("dataNetwork", safe {
            if (Build.VERSION.SDK_INT >= 30) networkTypeLabel(tm.dataNetworkType) else "Unavailable"
        })
        setCellularField("voiceNetwork", safe {
            if (Build.VERSION.SDK_INT >= 30) networkTypeLabel(tm.voiceNetworkType) else "Unavailable"
        })
        setCellularField("roaming", safe { tm.isNetworkRoaming.toString() })
        setCellularField("servingBand", servingBandValue(tm))
    }

    private fun servingBandValue(tm: TelephonyManager): String {
        if (!wifiAccessGranted()) return "Unavailable (needs location)"
        return try {
            val infos: List<CellInfo>? = tm.allCellInfo
            val cell = infos?.firstOrNull { it.isRegistered } ?: infos?.firstOrNull() ?: return "Unavailable"
            when (cell) {
                is CellInfoLte -> {
                    // No getBand() on CellIdentityLte; band derives from EARFCN.
                    if (Build.VERSION.SDK_INT >= 28) {
                        val id = cell.cellIdentity
                        "LTE (EARFCN ${id.earfcn}, ${id.bandwidth / 1000} MHz)"
                    } else {
                        "LTE connected"
                    }
                }
                is CellInfoNr -> {
                    val id = cell.cellIdentity as? CellIdentityNr
                    if (id != null && Build.VERSION.SDK_INT >= 30) {
                        "5G NR (NRARFCN ${id.nrarfcn})"
                    } else {
                        "5G NR connected"
                    }
                }
                is CellInfoWcdma -> "WCDMA connected"
                is CellInfoGsm -> {
                    if (Build.VERSION.SDK_INT >= 28) {
                        "GSM (ARFCN ${cell.cellIdentity.arfcn})"
                    } else {
                        "GSM connected"
                    }
                }
                is CellInfoCdma -> "CDMA connected"
                else -> "Connected"
            }
        } catch (e: Exception) {
            "Unavailable"
        }
    }

    private fun refreshWifiFields() {
        try {
            refreshWifiFieldsInner()
        } catch (e: Exception) {
            try {
                setAllWifiFields("Unavailable")
            } catch (_: Exception) {
            }
        }
    }

    @Suppress("DEPRECATION") // WifiManager connection/DHCP accessors (no lighter public API)
    private fun refreshWifiFieldsInner() {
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
        val body = addSection(container, "CPU")
        addField(body, "Available Cores", cpu["availableCores"] ?: "Unavailable")
        addField(body, "Total Cores", cpu["totalCores"] ?: "Unavailable")
        addField(body, "Max Frequency", cpu["maxFrequency"] ?: "Unavailable")
        addField(body, "Min Frequency", cpu["minFrequency"] ?: "Unavailable")
        addField(body, "Governor", cpu["governor"] ?: "Unavailable")
        addField(body, "Hardware", cpu["hardware"] ?: "Unavailable")
        addField(body, "CPU Features", cpu["features"] ?: "Unavailable")
        addField(body, "Model Name", cpu["modelName"] ?: "Unavailable")
        addField(body, "Kernel Architecture", cpu["kernelArchitecture"] ?: "Unavailable")
        addField(body, "BogoMIPS", cpu["bogoMips"] ?: "Unavailable")
        addField(
            body, "Per-Core Max Frequencies",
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
        val body = addSection(container, "Sensors")
        addField(body, "Sensor Count", sensors.size.toString())
        addField(
            body, "Sensors",
            if (sensors.isEmpty()) "Unavailable"
            else sensors.joinToString("\n") { s -> "${s.name.trim()} (${s.vendor.trim()}) [${sensorTypeLabel(s.type)}]" }
        )
    }

    // ------------------------------------------------------------------
    // Camera — CameraManager characteristics enumeration. Listing cameras
    // and reading characteristics needs no CAMERA permission (only opening
    // a camera does); each camera degrades to Unavailable on failure.
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // Sensor Data — live values, per-sensor Start/Stop (off by default).
    // Started sensors update at ~5 Hz and auto-stop after 5 minutes.
    // Leaving the app (unless "keep running" is on in Settings) stops
    // everything and finishes the Activity.
    // ------------------------------------------------------------------

    private fun sensorRowLabel(sensor: Sensor): String =
        "${sensor.name.trim()} (${sensor.vendor.trim()})"

    private fun addSensorDataSection(container: LinearLayout) {
        val body = addSection(container, "Sensor Data")
        addField(
            body, "Live Sensors",
            "All off — tap Start on a sensor to test it live for 5 minutes (auto-off)"
        )
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        for (sensor in sm.getSensorList(Sensor.TYPE_ALL)) {
            val label = sensorRowLabel(sensor)
            val valueView = TextView(this).apply {
                text = "$label: Off"
                textSize = 14f
                setTextIsSelectable(true)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val button = TextView(this).apply {
                text = "Start"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(129, 199, 132))
                setPadding(dp(12), dp(4), dp(12), dp(4))
                isClickable = true
                tag = "btn"
            }
            val row = SensorRow(sensor, valueView, button)
            button.setOnClickListener { toggleSensor(row) }
            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(6))
                addView(valueView)
                addView(button)
            }
            body.addView(rowLayout)
            sensorRows += row
        }
    }

    private fun toggleSensor(row: SensorRow) {
        if (row.listening) stopSensor(row) else startSensor(row)
    }

    private fun startSensor(row: SensorRow) {
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val values = event.values.joinToString(", ") {
                    String.format(Locale.US, "%.3f", it.toDouble())
                }
                row.valueView.text = "${sensorRowLabel(row.sensor)}: $values"
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        row.listener = listener
        val ok = sm.registerListener(listener, row.sensor, 200_000) // ~5 Hz updates
        if (!ok) {
            row.listener = null
            Toast.makeText(this, "Could not start ${row.sensor.name.trim()}", Toast.LENGTH_SHORT).show()
            return
        }
        row.listening = true
        row.button.text = "Stop"
        val stop = Runnable { stopSensor(row) }
        row.stopRunnable = stop
        sensorHandler.postDelayed(stop, 5 * 60 * 1000L) // auto-off after 5 minutes
    }

    private fun stopSensor(row: SensorRow) {
        row.stopRunnable?.let { sensorHandler.removeCallbacks(it) }
        row.stopRunnable = null
        row.listener?.let {
            (getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(it, row.sensor)
        }
        row.listener = null
        row.listening = false
        row.button.text = "Start"
        row.valueView.text = "${sensorRowLabel(row.sensor)}: Off"
    }

    private fun stopAllSensorData() {
        sensorRows.filter { it.listening }.forEach { stopSensor(it) }
    }

    override fun onBackPressed() {
        if (keepRunningInBackground) {
            moveTaskToBack(true)
        } else {
            stopAllSensorData()
            finish()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!suppressLeaveFinish && !permissionRequestInFlight && !keepRunningInBackground) {
            stopAllSensorData()
            finish()
        }
    }

    override fun onDestroy() {
        stopAllSensorData()
        sensorHandler.removeCallbacksAndMessages(null)
        refreshHandler.removeCallbacks(refreshRunnable)
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Installed Apps — opens AppsActivity (searchable list + APK backup).
    // List follows Android package-visibility rules (no QUERY_ALL_PACKAGES).
    // ------------------------------------------------------------------

    private fun addInstalledAppsSection(container: LinearLayout) {
        val body = addSection(container, "Installed Apps")
        val row = addField(body, "Installed Apps", "Tap to open search, list and APK backup")
        row.typeface = Typeface.DEFAULT_BOLD
        row.setTextColor(Color.rgb(129, 199, 132))
        row.setTextIsSelectable(false)
        row.isClickable = true
        row.setOnClickListener {
            suppressLeaveFinish = true
            startActivity(Intent(this, AppsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        suppressLeaveFinish = false
    }

    private fun addCameraSection(container: LinearLayout) {
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val ids = try {
            cm.cameraIdList.toList()
        } catch (e: Exception) {
            emptyList()
        }
        val body = addSection(container, "Camera")
        addField(body, "Camera Count", ids.size.toString())
        addField(
            body, "Cameras",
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

/** Used/total → whole percent 0..100 (total ≤ 0 → 0, used clamped to total). */
internal fun capacityPercent(used: Long, total: Long): Int {
    if (total <= 0) return 0
    val clamped = used.coerceIn(0, total)
    return ((clamped * 100) / total).toInt()
}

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

/** TelephonyManager network type ints → display label (0=UNKNOWN 1=GPRS 2=EDGE 3=UMTS 10=HSPA 13=LTE 19=LTE_CA 20=NR). */
internal fun networkTypeLabel(type: Int): String = when (type) {
    1 -> "2G GPRS"
    2 -> "2G EDGE"
    16 -> "2G GSM"
    3 -> "3G UMTS"
    8, 9, 10, 15 -> "3G HSPA"
    13 -> "4G LTE"
    19 -> "4G LTE (CA)"
    20 -> "5G NR"
    18 -> "WLAN"
    0 -> "Unknown"
    else -> "type $type"
}

/** TelephonyManager phone type ints → label (0=NONE 1=GSM 2=CDMA 3=SIP). */
internal fun phoneTypeLabel(type: Int): String = when (type) {
    1 -> "GSM"
    2 -> "CDMA"
    3 -> "SIP"
    0 -> "None"
    else -> "type $type"
}

/** TelephonyManager SIM state ints → label. */
internal fun simStateLabel(state: Int): String = when (state) {
    0 -> "Unknown"
    1 -> "Absent"
    2 -> "PIN required"
    3 -> "PUK required"
    4 -> "Network locked"
    5 -> "Ready"
    6 -> "Not ready"
    10 -> "Card IO error"
    11 -> "Card restricted"
    12 -> "Loaded"
    else -> "state $state"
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

/** Settings theme pref → platform theme resource. Null/unknown = system. */
internal fun themeResFor(pref: String?, nightMode: Boolean): Int = when (pref) {
    "light" -> android.R.style.Theme_Material_Light
    "dark" -> android.R.style.Theme_Material
    else -> if (nightMode) android.R.style.Theme_Material else android.R.style.Theme_Material_Light
}

internal fun escapeXml(s: String, attribute: Boolean): String {
    val escaped = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return if (attribute) escaped.replace("\"", "&quot;") else escaped
}

internal fun csvCell(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

/**
 * Writes [bytes] to Downloads/SystemInfoExports (API 29+ via MediaStore,
 * no storage permission) or the app-specific external dir on older APIs.
 * Shared by export (MainActivity); APK backup has its own saver.
 */
internal fun saveBytesToDownloads(
    context: Context,
    fileName: String,
    mimeType: String,
    bytes: ByteArray
): Pair<Boolean, String> {
    return try {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/SystemInfoExports"
                )
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false to "Could not create file in Downloads"
            val written = resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                bytes.size
            } ?: 0
            if (written <= 0) {
                false to "Export failed: nothing was written"
            } else {
                true to "Saved to Downloads/SystemInfoExports/$fileName"
            }
        } else {
            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "SystemInfoExports")
                .apply { mkdirs() }
            val dest = File(dir, fileName)
            dest.writeBytes(bytes)
            true to "Saved to ${dest.absolutePath}"
        }
    } catch (e: Exception) {
        false to "Export failed: ${e.message}"
    }
}
