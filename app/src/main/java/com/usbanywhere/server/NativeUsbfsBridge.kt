package com.usbanywhere.server

/**
 * Clean-room JNI bridge to Linux usbfs ioctls on a borrowed UsbDeviceConnection file descriptor.
 * Enables native Isochronous transfers and real kernel CLEAR_HALT without root permissions.
 * Falls back gracefully when running under JVM unit tests where native libraries are absent.
 */
object NativeUsbfsBridge {
    const val RESULT_COMPLETED = 1
    const val RESULT_TIMEOUT = 0
    const val RESULT_CANCELED = -2
    const val RESULT_ENODEV = -19

    const val DEFAULT_KEEPALIVE_IDLE_SEC = 60
    const val DEFAULT_KEEPALIVE_INTERVAL_SEC = 10
    const val DEFAULT_KEEPALIVE_PROBE_COUNT = 4

    val isAvailable: Boolean = try {
        System.loadLibrary("usbfs_bridge")
        true
    } catch (_: Throwable) {
        false
    }

    external fun nativeCreateSession(fd: Int): Long

    /** Sets TCP keepalive timers on a duplicated socket descriptor (caller owns and closes the duplicate). */
    external fun nativeConfigureTcpKeepAlive(fd: Int, idleSec: Int, intervalSec: Int, probeCount: Int): Boolean

    internal fun isValidKeepAliveConfig(idleSec: Int, intervalSec: Int, probeCount: Int): Boolean =
        idleSec > 0 && intervalSec > 0 && probeCount > 0

    /**
     * Applies kernel TCP keepalive probes to a connected socket on Android 10+ (API 29+),
     * where ParcelFileDescriptor.fromSocket duplicates the underlying descriptor safely.
     * On API 26-28 or JVM tests it leaves the socket untouched and returns false.
     */
    fun configureTcpKeepAlive(
        socket: java.net.Socket,
        idleSec: Int = DEFAULT_KEEPALIVE_IDLE_SEC,
        intervalSec: Int = DEFAULT_KEEPALIVE_INTERVAL_SEC,
        probeCount: Int = DEFAULT_KEEPALIVE_PROBE_COUNT,
        sdkInt: Int = android.os.Build.VERSION.SDK_INT
    ): Boolean {
        if (!isAvailable || sdkInt < android.os.Build.VERSION_CODES.Q) return false
        if (!isValidKeepAliveConfig(idleSec, intervalSec, probeCount)) return false
        return runCatching {
            android.os.ParcelFileDescriptor.fromSocket(socket)?.use { pfd ->
                nativeConfigureTcpKeepAlive(pfd.fd, idleSec, intervalSec, probeCount)
            } == true
        }.getOrDefault(false)
    }

    external fun nativeClearHalt(fd: Int, endpointAddress: Int): Int

    external fun nativeSubmitBulkOrInt(
        handle: Long,
        seqNum: Int,
        epAddr: Int,
        isInterrupt: Boolean,
        isIn: Boolean,
        wireFlags: Int,
        bufferLength: Int,
        outData: ByteArray?
    ): Int

    external fun nativeSubmitIso(
        handle: Long,
        seqNum: Int,
        epAddr: Int,
        isIn: Boolean,
        bufferLength: Int,
        numPackets: Int,
        outData: ByteArray?,
        isoDescriptorsBE: ByteArray
    ): Int

    external fun nativeCancelUrb(handle: Long, seqNum: Int): Int

    external fun nativeCancelAll(handle: Long)

    external fun nativeReapUrb(handle: Long, timeoutMs: Int, metaOut: IntArray): Array<ByteArray?>?

    external fun nativeDestroySession(handle: Long)
}
