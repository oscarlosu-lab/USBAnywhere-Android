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

    val isAvailable: Boolean = try {
        System.loadLibrary("usbfs_bridge")
        true
    } catch (_: Throwable) {
        false
    }

    external fun nativeCreateSession(fd: Int): Long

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
