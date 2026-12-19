package com.ni6hant.systeminfo

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.util.Locale

/**
 * Installed-apps browser: searchable list (system apps first, then
 * alphabetical), tap an app for details + APK backup.
 *
 * Deliberately does NOT declare QUERY_ALL_PACKAGES (Play-restricted):
 * on Android 11+ the list is limited by package visibility to apps the
 * system lets us query. Bundles (.aab) cannot be produced from an
 * installed app — backup is the app's base APK (split apps: base only).
 */
class AppsActivity : Activity() {

    private data class AppEntry(
        val label: String,
        val packageName: String,
        val versionName: String?,
        val isSystem: Boolean,
        val info: ApplicationInfo
    )

    private var allApps: List<AppEntry> = emptyList()
    private var filtered: List<AppEntry> = emptyList()
    private lateinit var listView: ListView
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val themePref = getSharedPreferences("settings", MODE_PRIVATE).getString("theme", null)
        setTheme(
            themeResFor(
                themePref,
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            )
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val side = (16 * resources.displayMetrics.density).toInt()
            setPadding(side, 0, side, 0)
        }
        padForEdgeToEdge(this, root)

        val search = EditText(this).apply {
            hint = "Search apps by name or package…"
            setSingleLine(true)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = applyFilter(s?.toString().orEmpty())
            })
        }
        statusView = TextView(this).apply {
            text = "Loading apps…"
            textSize = 13f
            setPadding(0, (8 * resources.displayMetrics.density).toInt(), 0, (8 * resources.displayMetrics.density).toInt())
        }
        listView = ListView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
            setOnItemClickListener { _, _, position, _ ->
                filtered.getOrNull(position)?.let { showAppDialog(it) }
            }
        }
        root.addView(search)
        root.addView(statusView)
        root.addView(listView)
        setContentView(root)

        Thread {
            val entries = loadInstalledApps()
            runOnUiThread {
                allApps = entries
                applyFilter("")
            }
        }.start()
    }

    private fun loadInstalledApps(): List<AppEntry> {
        val pm = packageManager
        @Suppress("DEPRECATION") // flagless overload; visibility rules still apply
        val infos = pm.getInstalledApplications(0)
        return infos.map { info ->
            val version = try {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(info.packageName, 0).versionName
            } catch (e: Exception) {
                null
            }
            AppEntry(
                label = pm.getApplicationLabel(info).toString(),
                packageName = info.packageName,
                versionName = version,
                isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                info = info
            )
        }.sortedWith(
            compareByDescending<AppEntry> { it.isSystem }
                .thenBy { it.label.lowercase(Locale.US) }
        )
    }

    private fun applyFilter(query: String) {
        val q = query.trim().lowercase(Locale.US)
        filtered = if (q.isEmpty()) {
            allApps
        } else {
            allApps.filter {
                it.label.lowercase(Locale.US).contains(q) ||
                    it.packageName.lowercase(Locale.US).contains(q)
            }
        }
        val rows = filtered.map { entry ->
            buildString {
                append(entry.label)
                append(" — ")
                append(entry.packageName)
                append(if (entry.isSystem) " (System)" else " (User)")
                entry.versionName?.let { append(" · v$it") }
            }
        }
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, rows)
        if (allApps.isNotEmpty()) {
            statusView.text = "${filtered.size} of ${allApps.size} apps — system apps first"
        }
    }

    private fun showAppDialog(entry: AppEntry) {
        val splitNote = if (!entry.info.splitSourceDirs.isNullOrEmpty()) {
            "\n\nSplit app: only the base APK can be backed up (may be incomplete)."
        } else {
            ""
        }
        val message = buildString {
            append("Package: ${entry.packageName}\n")
            append("Version: ${entry.versionName ?: "Unknown"}\n")
            append("Type: ${if (entry.isSystem) "System app" else "User app"}")
            append(splitNote)
        }
        AlertDialog.Builder(this)
            .setTitle(entry.label)
            .setMessage(message)
            .setPositiveButton("Backup APK") { _, _ ->
                val (ok, msg) = backupApkToDownloads(this, entry.info, entry.label)
                Toast.makeText(this, msg, if (ok) Toast.LENGTH_LONG else Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }
}

/** Same edge-to-edge padding as MainActivity (API 35+: bars; 30–34: fits). */
internal fun padForEdgeToEdge(activity: Activity, root: View) {
    if (Build.VERSION.SDK_INT >= 35) {
        fun dimenPx(name: String): Int {
            val id = activity.resources.getIdentifier(name, "dimen", "android")
            return if (id == 0) 0 else activity.resources.getDimensionPixelSize(id)
        }
        val ta = activity.theme.obtainStyledAttributes(intArrayOf(android.R.attr.actionBarSize))
        val actionBarPx = ta.getDimensionPixelSize(0, 0)
        ta.recycle()
        val left = root.paddingLeft
        val right = root.paddingRight
        root.setPadding(
            left,
            dimenPx("status_bar_height") + actionBarPx,
            right,
            dimenPx("navigation_bar_height")
        )
    } else if (Build.VERSION.SDK_INT >= 30) {
        activity.window.setDecorFitsSystemWindows(true)
    }
}

/**
 * Copies an app's base APK to Downloads/SystemInfoBackups (API 29+ via
 * MediaStore, no storage permission) or the app-specific external dir on
 * older versions. Returns success flag + user-facing message.
 */
internal fun backupApkToDownloads(
    context: Context,
    info: ApplicationInfo,
    label: String
): Pair<Boolean, String> {
    val source = File(info.sourceDir)
    if (!source.exists()) return false to "APK file not found for $label"
    val safeLabel = label.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').ifEmpty { "app" }
    val fileName = "${safeLabel}_${info.packageName}.apk"
    val splitNote = if (!info.splitSourceDirs.isNullOrEmpty()) {
        "\nNote: split app — only the base APK was backed up (may be incomplete)."
    } else {
        ""
    }
    return try {
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(
                    MediaStore.Downloads.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/SystemInfoBackups"
                )
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false to "Could not create file in Downloads"
            val copied = resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(source).use { input -> input.copyTo(out) }
            } ?: 0
            if (copied <= 0) {
                false to "Backup failed: nothing was copied"
            } else {
                true to "Saved to Downloads/SystemInfoBackups/$fileName$splitNote"
            }
        } else {
            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "SystemInfoBackups")
                .apply { mkdirs() }
            val dest = File(dir, fileName)
            FileInputStream(source).use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            }
            true to "Saved to ${dest.absolutePath}$splitNote"
        }
    } catch (e: Exception) {
        false to "Backup failed: ${e.message}"
    }
}
