package com.ni6hant.systeminfo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit tests for the pure helpers in MainActivity.kt (no Android needed). */
class SystemInfoHelpersTest {

    @Test
    fun `formatBytes handles zero and negative`() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("0 B", formatBytes(-1024))
    }

    @Test
    fun `formatBytes scales units`() {
        assertEquals("512.0 B", formatBytes(512))
        assertEquals("1.0 KB", formatBytes(1024))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("1.0 MB", formatBytes(1024L * 1024))
        assertEquals("1.0 GB", formatBytes(1024L * 1024 * 1024))
        assertEquals("1.0 TB", formatBytes(1024L * 1024 * 1024 * 1024))
    }

    @Test
    fun `formatBytes clamps at TB`() {
        assertTrue(formatBytes(Long.MAX_VALUE).endsWith(" TB"))
    }

    @Test
    fun `intToIp formats little-endian IPv4`() {
        assertEquals("0.0.0.0", intToIp(0))
        assertEquals("255.255.255.255", intToIp(-1))
        val ip = 192 or (168 shl 8) or (1 shl 16) or (5 shl 24)
        assertEquals("192.168.1.5", intToIp(ip))
    }

    @Test
    fun `densityBucket thresholds`() {
        assertEquals("ldpi", densityBucket(120))
        assertEquals("mdpi", densityBucket(160))
        assertEquals("hdpi", densityBucket(240))
        assertEquals("xhdpi", densityBucket(320))
        assertEquals("xxhdpi", densityBucket(480))
        assertEquals("xxxhdpi", densityBucket(640))
        assertEquals("ldpi", densityBucket(139))
        assertEquals("mdpi", densityBucket(140))
        assertEquals("xhdpi", densityBucket(399))
        assertEquals("xxhdpi", densityBucket(400))
    }

    @Test
    fun `parseTotalCores parses range format`() {
        assertEquals("8", parseTotalCores("0-7", "4"))
        assertEquals("4", parseTotalCores("0-3", "8"))
        assertEquals("8", parseTotalCores("0-7\n", "4"))
    }

    @Test
    fun `parseTotalCores falls back on unexpected formats`() {
        assertEquals("4", parseTotalCores("0", "4")) // single-core file has no dash
        assertEquals("4", parseTotalCores("", "4"))
        assertEquals("4", parseTotalCores(null, "4"))
        assertEquals("4", parseTotalCores("abc-def", "4"))
        assertEquals("4", parseTotalCores("0-7-9", "4"))
    }

    // BatteryManager status/health/plugged constants as literal ints:
    // STATUS: unknown=1 charging=2 discharging=3 not_charging=4 full=5
    // HEALTH: unknown=1 good=2 overheat=3 dead=4 over_voltage=5 unspecified=6 cold=7
    // PLUGGED bits: AC=1 USB=2 Wireless=4 Dock=8

    @Test
    fun `battery labels map status health and plugged`() {
        assertEquals("charging", batteryStatusLabel(2))
        assertEquals("discharging", batteryStatusLabel(3))
        assertEquals("full", batteryStatusLabel(5))
        assertEquals("connectedNotCharging", batteryStatusLabel(4))
        assertEquals("unknown", batteryStatusLabel(1))
        assertEquals("unknown", batteryStatusLabel(-1))

        assertEquals("good", batteryHealthLabel(2))
        assertEquals("overheat", batteryHealthLabel(3))
        assertEquals("dead", batteryHealthLabel(4))
        assertEquals("over voltage", batteryHealthLabel(5))
        assertEquals("unspecified failure", batteryHealthLabel(6))
        assertEquals("cold", batteryHealthLabel(7))
        assertEquals("unknown", batteryHealthLabel(1))

        assertEquals("Not plugged", pluggedLabel(0))
        assertEquals("AC", pluggedLabel(1))
        assertEquals("USB", pluggedLabel(2))
        assertEquals("Wireless", pluggedLabel(4))
        assertEquals("Dock", pluggedLabel(8))
        assertEquals("AC, USB", pluggedLabel(3))
        assertEquals("AC, USB, Wireless, Dock", pluggedLabel(15))
    }

    @Test
    fun `formatUptime formats clock and days`() {
        assertEquals("00:00:00", formatUptime(0))
        assertEquals("00:00:00", formatUptime(-5000))
        assertEquals("01:01:01", formatUptime(3_661_000))
        assertEquals("00:00:59", formatUptime(59_999))
        assertEquals("1d 01:01:01", formatUptime(90_061_000))
        assertEquals("2d 00:00:00", formatUptime(172_800_000))
    }

    @Test
    fun `glEsVersionString decodes packed version`() {
        assertEquals("Unavailable", glEsVersionString(0))
        assertEquals("3.2", glEsVersionString((3 shl 16) or 2))
        assertEquals("2.0", glEsVersionString(2 shl 16))
        assertEquals("3.10", glEsVersionString((3 shl 16) or 10))
    }

    @Test
    fun `cameraFacingLabel maps lens facing`() {
        assertEquals("Front", cameraFacingLabel(0))
        assertEquals("Back", cameraFacingLabel(1))
        assertEquals("External", cameraFacingLabel(2))
        assertEquals("Unknown", cameraFacingLabel(-1))
        assertEquals("Unknown", cameraFacingLabel(99))
    }

    @Test
    fun `sensorTypeLabel maps common types`() {
        assertEquals("accelerometer", sensorTypeLabel(1))
        assertEquals("gyroscope", sensorTypeLabel(4))
        assertEquals("light", sensorTypeLabel(5))
        assertEquals("proximity", sensorTypeLabel(8))
        assertEquals("step counter", sensorTypeLabel(19))
        assertEquals("type 999", sensorTypeLabel(999))
    }

    @Test
    fun `parseMemInfo parses kB values and skips junk`() {
        val text = """
            MemTotal:        5633304 kB
            MemFree:          243716 kB
            SwapTotal:             0 kB
            HugePages_Total:       0
            garbage line without any colon numbers
            Broken: notanumber kB
            : 123 kB
        """.trimIndent()
        val parsed = parseMemInfo(text)
        assertEquals(5633304L, parsed["MemTotal"])
        assertEquals(243716L, parsed["MemFree"])
        assertEquals(0L, parsed["SwapTotal"])
        assertEquals(0L, parsed["HugePages_Total"])
        assertTrue("Broken" !in parsed)
        assertTrue("" !in parsed)
    }

    @Test
    fun `cpuInfoValue extracts after-colon text`() {
        val text = """
            Processor	: AArch64 Processor rev 14 (aarch64)
            BogoMIPS	: 38.00
            CPU architecture: 8
            Hardware	: Qualcomm Technologies, Inc SDMMAGPIE
        """.trimIndent()
        assertEquals("AArch64 Processor rev 14 (aarch64)", cpuInfoValue(text, "Processor"))
        assertEquals("38.00", cpuInfoValue(text, "BogoMIPS"))
        assertEquals("8", cpuInfoValue(text, "CPU architecture"))
        assertEquals("Unavailable", cpuInfoValue(text, "model name"))
        assertEquals("Unavailable", cpuInfoValue("", "BogoMIPS"))
    }

    @Test
    fun `netmaskFromPrefix handles boundaries`() {
        assertEquals("0.0.0.0", netmaskFromPrefix(0))
        assertEquals("255.0.0.0", netmaskFromPrefix(8))
        assertEquals("255.255.255.0", netmaskFromPrefix(24))
        assertEquals("255.255.255.254", netmaskFromPrefix(31))
        assertEquals("255.255.255.255", netmaskFromPrefix(32))
        assertEquals("255.128.0.0", netmaskFromPrefix(9))
        assertEquals("Unavailable", netmaskFromPrefix(-1))
        assertEquals("Unavailable", netmaskFromPrefix(33))
    }

    @Test
    fun `broadcastFromIpv4 sets host bits`() {
        assertEquals("192.168.29.255", broadcastFromIpv4("192.168.29.92", 24))
        assertEquals("10.255.255.255", broadcastFromIpv4("10.0.0.5", 8))
        assertEquals("10.0.0.5", broadcastFromIpv4("10.0.0.5", 31)) // /31: .5 is own broadcast
        assertEquals("10.0.0.5", broadcastFromIpv4("10.0.0.5", 32)) // /32: host mask 0, ip unchanged
        assertEquals("255.255.255.255", broadcastFromIpv4("10.0.0.5", 0))
        assertEquals("172.16.31.255", broadcastFromIpv4("172.16.20.3", 20))
    }

    @Test
    fun `broadcastFromIpv4 rejects invalid input`() {
        assertEquals("Unavailable", broadcastFromIpv4("192.168.1", 24))
        assertEquals("Unavailable", broadcastFromIpv4("999.1.1.1", 24))
        assertEquals("Unavailable", broadcastFromIpv4("a.b.c.d", 24))
        assertEquals("Unavailable", broadcastFromIpv4("10.0.0.1", 33))
        assertEquals("Unavailable", broadcastFromIpv4("10.0.0.1", -1))
        assertEquals("Unavailable", broadcastFromIpv4("", 24))
    }

    @Test
    fun `formatRefreshRate trims device float noise`() {
        assertEquals("120 Hz", formatRefreshRate(120.00001f))
        assertEquals("60 Hz", formatRefreshRate(60.000004f))
        assertEquals("59.9 Hz", formatRefreshRate(59.94f))
        assertEquals("90 Hz", formatRefreshRate(90f))
        assertEquals("Unavailable", formatRefreshRate(0f))
        assertEquals("Unavailable", formatRefreshRate(-60f))
        assertEquals("Unavailable", formatRefreshRate(Float.NaN))
    }

    @Test
    fun `cellular labels map telephony ints`() {
        assertEquals("5G NR", networkTypeLabel(20))
        assertEquals("4G LTE", networkTypeLabel(13))
        assertEquals("4G LTE (CA)", networkTypeLabel(19))
        assertEquals("3G HSPA", networkTypeLabel(10))
        assertEquals("2G EDGE", networkTypeLabel(2))
        assertEquals("Unknown", networkTypeLabel(0))
        assertEquals("type 99", networkTypeLabel(99))

        assertEquals("GSM", phoneTypeLabel(1))
        assertEquals("CDMA", phoneTypeLabel(2))
        assertEquals("SIP", phoneTypeLabel(3))
        assertEquals("None", phoneTypeLabel(0))
        assertEquals("type 9", phoneTypeLabel(9))

        assertEquals("Ready", simStateLabel(5))
        assertEquals("Absent", simStateLabel(1))
        assertEquals("PIN required", simStateLabel(2))
        assertEquals("Loaded", simStateLabel(12))
        assertEquals("Unknown", simStateLabel(0))
        assertEquals("state 42", simStateLabel(42))
    }

    @Test
    fun `themeResFor resolves settings`() {
        assertEquals(android.R.style.Theme_Material_Light, themeResFor("light", true))
        assertEquals(android.R.style.Theme_Material_Light, themeResFor("light", false))
        assertEquals(android.R.style.Theme_Material, themeResFor("dark", false))
        assertEquals(R.style.AppTheme_Black, themeResFor("black", false))
        assertEquals(R.style.AppTheme_Black, themeResFor("black", true))
        assertEquals(R.style.AppTheme_Sepia, themeResFor("sepia", false))
        assertEquals(R.style.AppTheme_Sepia, themeResFor("sepia", true))
        assertEquals(android.R.style.Theme_Material, themeResFor("system", true))
        assertEquals(android.R.style.Theme_Material_Light, themeResFor("system", false))
        assertEquals(android.R.style.Theme_Material, themeResFor(null, true))
        assertEquals(android.R.style.Theme_Material_Light, themeResFor("bogus", false))
    }

    @Test
    fun `escapeXml escapes text and attributes`() {
        assertEquals("a &amp; b &lt;x&gt;", escapeXml("a & b <x>", false))
        assertEquals("say &quot;hi&quot; &amp; &lt;go&gt;", escapeXml("say \"hi\" & <go>", true))
        assertEquals("plain", escapeXml("plain", true))
    }

    @Test
    fun `csvCell quotes and doubles quotes`() {
        assertEquals("\"plain\"", csvCell("plain"))
        assertEquals("\"a,b\"", csvCell("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", csvCell("say \"hi\""))
        assertEquals("\"line1\nline2\"", csvCell("line1\nline2"))
    }

    @Test
    fun `capacityPercent handles fractions and edges`() {
        assertEquals(0, capacityPercent(0, 100))
        assertEquals(50, capacityPercent(50, 100))
        assertEquals(33, capacityPercent(1, 3))
        assertEquals(100, capacityPercent(100, 100))
        assertEquals(100, capacityPercent(150, 100)) // clamped to total
        assertEquals(0, capacityPercent(-5, 100))
        assertEquals(0, capacityPercent(10, 0))
        assertEquals(0, capacityPercent(10, -1))
        assertEquals(48, capacityPercent(2_600, 5_400))
    }

    @Test
    fun `formatRefreshRates dedupes and sorts numerically`() {
        assertEquals("60 Hz, 90 Hz, 120 Hz", formatRefreshRates(floatArrayOf(120f, 60f, 120f, 90f)))
        assertEquals("120 Hz", formatRefreshRates(floatArrayOf(120.00001f, 120f)))
        assertEquals("Unavailable", formatRefreshRates(floatArrayOf()))
        assertEquals("Unavailable", formatRefreshRates(floatArrayOf(0f, -1f)))
    }
}
