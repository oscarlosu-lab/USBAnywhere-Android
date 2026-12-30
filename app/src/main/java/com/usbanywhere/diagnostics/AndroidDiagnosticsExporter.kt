package com.usbanywhere.diagnostics

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Process
import androidx.core.content.FileProvider
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class DiagnosticSnapshot(
    val appName: String,
    val appVersion: String,
    val versionCode: Int,
    val deviceModel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val serverPort: Int,
    val sunshinePort: Int,
    val bindAddress: String,
    val isRootAvailable: Boolean,
    val esports8000Hz: Boolean,
    val keepAwake: Boolean,
    val autostartOnBoot: Boolean,
    val autostartOnUsb: Boolean,
    val kioskMode: Boolean,
    val usbDevicesSummary: List<String>,
    val appLogs: List<String>,
    val logcatLines: List<String> = emptyList(),
    val secureOnlyMode: Boolean = false,
    val approvedClientCount: Int = 0,
    val serverPinPreview: String = ""
)

object AndroidDiagnosticsExporter {

    fun buildSummaryText(snapshot: DiagnosticSnapshot): String {
        val sb = StringBuilder()
        sb.appendLine("=== ${snapshot.appName} Android Diagnostic Report ===")
        sb.appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date())}")
        sb.appendLine("Version: ${snapshot.appVersion} (code ${snapshot.versionCode})")
        sb.appendLine("Device: ${snapshot.deviceModel}")
        sb.appendLine("Android: ${snapshot.androidVersion} (API ${snapshot.sdkInt})")
        sb.appendLine("Root Available: ${snapshot.isRootAvailable}")
        sb.appendLine("Server Port: ${snapshot.serverPort} | Sunshine Port: ${snapshot.sunshinePort}")
        sb.appendLine("Secure Pairing (mTLS): secureOnly=${snapshot.secureOnlyMode}, approvedClients=${snapshot.approvedClientCount}, serverPin=${snapshot.serverPinPreview.ifBlank { "(none)" }}")
        sb.appendLine("Bind Address: ${if (snapshot.bindAddress.isBlank()) "0.0.0.0 (All)" else redactUsbSummaryEntry(snapshot.bindAddress)}")
        sb.appendLine(
            "Flags: esports8000Hz=${snapshot.esports8000Hz}, keepAwake=${snapshot.keepAwake}, " +
                "autostartOnBoot=${snapshot.autostartOnBoot}, autostartOnUsb=${snapshot.autostartOnUsb}, kioskMode=${snapshot.kioskMode}"
        )
        sb.appendLine()
        sb.appendLine("Attached USB Devices (${snapshot.usbDevicesSummary.size}):")
        if (snapshot.usbDevicesSummary.isEmpty()) {
            sb.appendLine("  (none)")
        } else {
            snapshot.usbDevicesSummary.forEach { sb.appendLine("  ${redactUsbSummaryEntry(it)}") }
        }
        sb.appendLine()
        sb.appendLine("Recent App Logs (${snapshot.appLogs.size}):")
        snapshot.appLogs.take(150).forEach { sb.appendLine("  ${redactUsbSummaryEntry(it)}") }
        return sb.toString()
    }

    private val ipv4Regex = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val ipv6Regex = Regex("""(?i)(?:\b(?:[0-9a-f]{1,4}:){1,7}:(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4})*)?\b|\b(?:[0-9a-f]{1,4}:){3,}[0-9a-f]{1,4}\b)""")
    private val unixPathRegex = Regex("""(?<![A-Za-z0-9_])/(?:[A-Za-z0-9._-]+/)+[A-Za-z0-9._-]*""")
    private val windowsPathRegex = Regex("""[A-Za-z]:\\(?:[^\\|\r\n]+\\)*[^\\|\r\n]*""")
    private val serialFieldRegex = Regex("""(?i)\b(serial(?:_?number)?|sn)\s*[:=]\s*[^\s|,;]+""")
    private val hostFieldRegex = Regex("""(?i)\b(host(?:name)?)\s*[:=]\s*[^\s|,;]+""")
    private val localDomainRegex = Regex("""(?i)\b[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:local|lan|home|internal|arpa)\b""")

    internal fun redactUsbSummaryEntry(entry: String): String {
        return entry
            .replace(unixPathRegex, "[redacted-path]")
            .replace(windowsPathRegex, "[redacted-path]")
            .replace(ipv4Regex, "[redacted-ip]")
            .replace(ipv6Regex, "[redacted-ip]")
            .replace(serialFieldRegex) { "${it.groupValues[1]}=[redacted]" }
            .replace(hostFieldRegex) { "${it.groupValues[1]}=[redacted]" }
            .replace(localDomainRegex, "[redacted-host]")
    }

    private fun escapeJsonString(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    fun buildHardwareFingerprintJson(snapshot: DiagnosticSnapshot): String {
        val redactedDevices = snapshot.usbDevicesSummary.map { redactUsbSummaryEntry(it) }
        val sb = StringBuilder()
        sb.appendLine("{")
        sb.appendLine("  \"app_version\": \"${escapeJsonString(snapshot.appVersion)}\",")
        sb.appendLine("  \"android_sdk\": ${snapshot.sdkInt},")
        sb.appendLine("  \"device_model\": \"${escapeJsonString(snapshot.deviceModel)}\",")
        if (redactedDevices.isEmpty()) {
            sb.appendLine("  \"usb_devices\": []")
        } else {
            sb.appendLine("  \"usb_devices\": [")
            redactedDevices.forEachIndexed { index, device ->
                val comma = if (index < redactedDevices.lastIndex) "," else ""
                sb.appendLine("    \"${escapeJsonString(device)}\"$comma")
            }
            sb.appendLine("  ]")
        }
        sb.append("}")
        return sb.toString()
    }

    fun createDiagnosticZip(outputZip: File, snapshot: DiagnosticSnapshot): File {
        outputZip.parentFile?.mkdirs()
        if (outputZip.exists()) {
            outputZip.delete()
        }

        val summaryBytes = redactUsbSummaryEntry(buildSummaryText(snapshot)).toByteArray(Charsets.UTF_8)
        val appLogsBytes = snapshot.appLogs.joinToString("\n") { redactUsbSummaryEntry(it) }.toByteArray(Charsets.UTF_8)
        val logcatBytes = snapshot.logcatLines.joinToString("\n") { redactUsbSummaryEntry(it) }.toByteArray(Charsets.UTF_8)
        val fingerprintBytes = buildHardwareFingerprintJson(snapshot).toByteArray(Charsets.UTF_8)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip))).use { zos ->
            zos.putNextEntry(ZipEntry("summary.txt"))
            zos.write(summaryBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("app_logs.txt"))
            zos.write(appLogsBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("logcat.txt"))
            zos.write(logcatBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("hardware_fingerprint.json"))
            zos.write(fingerprintBytes)
            zos.closeEntry()
        }

        return outputZip
    }

    fun captureOwnLogcat(maxLines: Int = 400): List<String> {
        return try {
            val pid = Process.myPid()
            val proc = ProcessBuilder("/system/bin/logcat", "-d", "-t", maxLines.toString(), "--pid=$pid")
                .redirectErrorStream(true)
                .start()
            val lines = proc.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readLines().takeLast(maxLines)
            }
            proc.waitFor()
            lines
        } catch (e: Exception) {
            listOf("logcat capture unavailable: ${e.message}")
        }
    }

    fun collectConnectedUsbSummary(context: Context): List<String> {
        return try {
            val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return emptyList()
            usbManager.deviceList.values.map { dev ->
                val vidPid = String.format(Locale.US, "%04X:%04X", dev.vendorId, dev.productId)
                val hasPerm = try { usbManager.hasPermission(dev) } catch (_: Exception) { false }
                val product = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    dev.productName ?: "Unknown"
                } else {
                    "Unknown"
                }
                "$vidPid | ${dev.deviceName} | $product | class=${dev.deviceClass} | ifaces=${dev.interfaceCount} | perm=$hasPerm"
            }
        } catch (e: Exception) {
            listOf("USB enumeration error: ${e.message}")
        }
    }

    fun exportAndShare(context: Context, snapshot: DiagnosticSnapshot): Result<File> {
        return try {
            val diagDir = File(context.cacheDir, "diagnostics").apply { mkdirs() }
            diagDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(4)
                ?.forEach { it.delete() }

            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safePrefix = snapshot.appName.replace(" ", "")
            val outZip = File(diagDir, "${safePrefix}_Android_Diagnostics_$ts.zip")
            createDiagnosticZip(outZip, snapshot)

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outZip)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "${snapshot.appName} Android Diagnostics v${snapshot.appVersion}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Share Diagnostic Log").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(chooser)
            } catch (_: ActivityNotFoundException) {
                // Headless/TV devices without a share target still keep the generated ZIP in cache/diagnostics
            }
            Result.success(outZip)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
