package com.usbanywhere.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class AndroidDiagnosticsRedactionTest {

    @Test
    fun createDiagnosticZip_redactsAllFourEntries() {
        val tmpZip = File.createTempFile("diag-redact-", ".zip")
        try {
            val snapshot = DiagnosticSnapshot(
                appName = "TestApp",
                appVersion = "4.0.0",
                versionCode = 19,
                deviceModel = "Pixel Test",
                androidVersion = "17",
                sdkInt = 36,
                isRootAvailable = false,
                serverPort = 3240,
                sunshinePort = 47989,
                bindAddress = "192.0.2.42",
                esports8000Hz = false,
                keepAwake = true,
                autostartOnBoot = false,
                autostartOnUsb = false,
                kioskMode = false,
                usbDevicesSummary = listOf("bus=1-1 path=/dev/bus/usb/001/005 serial=SN999 host=mybox.local"),
                appLogs = listOf("Connected peer 192.0.2.55 and fe80::1234:abcd on /dev/bus/usb/001/005"),
                logcatLines = listOf("I/UsbIp: client 192.0.2.77 serial=XYZ123 host=nas.lan")
            )

            AndroidDiagnosticsExporter.createDiagnosticZip(tmpZip, snapshot)

            ZipFile(tmpZip).use { zf ->
                val expectedEntries = listOf("summary.txt", "app_logs.txt", "logcat.txt", "hardware_fingerprint.json")
                for (name in expectedEntries) {
                    val entry = zf.getEntry(name)
                    assertTrue("Missing zip entry: $name", entry != null)
                    val content = zf.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                    assertFalse("$name leaked IPv4", content.contains("192.0.2."))
                    assertFalse("$name leaked IPv6", content.contains("fe80::1234:abcd"))
                    assertFalse("$name leaked unix path", content.contains("/dev/bus/usb/001/005"))
                    assertFalse("$name leaked serial", content.contains("SN999") || content.contains("XYZ123"))
                    assertFalse("$name leaked host", content.contains("mybox.local") || content.contains("nas.lan"))
                }
            }
        } finally {
            tmpZip.delete()
        }
    }
}
