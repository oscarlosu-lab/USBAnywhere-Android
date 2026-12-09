package com.usbanywhere.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class AndroidDiagnosticsExporterTest {

    @Test
    fun buildSummaryAndCreateZip_producesValidUtf8Archive() {
        val snapshot = DiagnosticSnapshot(
            appName = "USBAnywhere",
            appVersion = "3.5.3",
            versionCode = 12,
            deviceModel = "TestDevice",
            androidVersion = "14",
            sdkInt = 34,
            serverPort = 3240,
            sunshinePort = 47989,
            bindAddress = "",
            isRootAvailable = false,
            esports8000Hz = true,
            keepAwake = true,
            autostartOnBoot = false,
            autostartOnUsb = false,
            kioskMode = false,
            usbDevicesSummary = listOf("34A4:0001 | /dev/bus/usb/001/002 | Dream Air"),
            appLogs = listOf("[12:00:00.000] Server initialized"),
            logcatLines = listOf("I/UsbIp: ready")
        )

        val summary = AndroidDiagnosticsExporter.buildSummaryText(snapshot)
        assertTrue(summary.contains("USBAnywhere Android Diagnostic Report"))
        assertTrue(summary.contains("3.5.3"))
        assertTrue(summary.contains("34A4:0001"))

        val tempZip = File.createTempFile("usbanywhere_android_diag_", ".zip")
        try {
            val out = AndroidDiagnosticsExporter.createDiagnosticZip(tempZip, snapshot)
            assertTrue(out.exists())
            assertTrue(out.length() > 100L)

            ZipFile(out).use { zip ->
                val summaryEntry = zip.getEntry("summary.txt")
                val appLogsEntry = zip.getEntry("app_logs.txt")
                val logcatEntry = zip.getEntry("logcat.txt")
                assertNotNull(summaryEntry)
                assertNotNull(appLogsEntry)
                assertNotNull(logcatEntry)

                val zipSummary = zip.getInputStream(summaryEntry).bufferedReader(Charsets.UTF_8).readText()
                assertTrue(zipSummary.contains("Dream Air"))
                assertFalse(zipSummary.isBlank())
            }
        } finally {
            tempZip.delete()
        }
    }
}
