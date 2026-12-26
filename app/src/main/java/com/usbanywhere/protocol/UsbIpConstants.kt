package com.usbanywhere.protocol

object UsbIpConstants {
    const val DEFAULT_PORT = 3240
    const val USBIP_VERSION = 0x0111 // USB/IP protocol version 1.1.1

    // Management OP Codes (Handshake)
    const val OP_REQ_DEVLIST: Short = 0x8005.toShort()
    const val OP_REP_DEVLIST: Short = 0x0005.toShort()
    const val OP_REQ_IMPORT: Short  = 0x8003.toShort()
    const val OP_REP_IMPORT: Short  = 0x0003.toShort()

    // URB Transfer Command Codes (Streaming)
    const val USBIP_CMD_SUBMIT = 0x00000001
    const val USBIP_RET_SUBMIT = 0x00000003
    const val USBIP_CMD_UNLINK = 0x00000002
    const val USBIP_RET_UNLINK = 0x00000004

    // Direction
    const val USBIP_DIR_OUT = 0 // Host -> Device
    const val USBIP_DIR_IN  = 1 // Device -> Host

    // Return Status Codes
    const val USBIP_STATUS_OK = 0
    const val USBIP_STATUS_ERROR = 1 // OP_REP_* management replies only

    // URB status codes are negative Linux errno values (what usbip clients expect)
    const val ENOENT = -2
    const val EIO = -5
    const val EAGAIN = -11
    const val EXDEV = -18
    const val ENODEV = -19
    const val EINVAL = -22
    const val EPIPE = -32
    const val EPROTO = -71
    const val EOVERFLOW = -75
    const val EILSEQ = -84
    const val ECONNRESET = -104
    const val ESHUTDOWN = -108
    const val ETIMEDOUT = -110

    // Speeds
    const val USB_SPEED_UNKNOWN = 0
    const val USB_SPEED_LOW = 1
    const val USB_SPEED_FULL = 2
    const val USB_SPEED_HIGH = 3
    const val USB_SPEED_WIRELESS = 4
    const val USB_SPEED_SUPER = 5

    // Sizes
    const val SYSFS_PATH_MAX = 256
    const val SYSFS_BUSID_SIZE = 32
    const val MAX_TRANSFER_BUFFER_LENGTH: Int = 1024 * 1024
    const val MAX_ISO_PACKETS: Int = 1024
    const val MAX_DEVLIST_DEVICES: Int = 128
    const val MAX_INTERFACES_PER_DEVICE: Int = 32
}
