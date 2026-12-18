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
}
