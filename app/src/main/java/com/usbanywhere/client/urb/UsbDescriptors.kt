package com.usbanywhere.client.urb

class RemoteEndpoint(val address: Int, val attributes: Int, val maxPacket: Int, val interval: Int) {
    val isIn get() = address and 0x80 != 0
    val isBulk get() = attributes and 3 == 2
    val isInterrupt get() = attributes and 3 == 3
}

class RemoteInterface(
    val number: Int,
    val usbClass: Int,
    val subclass: Int,
    val protocol: Int
) {
    val endpoints = mutableListOf<RemoteEndpoint>()
    var hidReportLength = 0

    fun bulk(isIn: Boolean) = endpoints.firstOrNull { it.isBulk && it.isIn == isIn }
    fun interrupt(isIn: Boolean) = endpoints.firstOrNull { it.isInterrupt && it.isIn == isIn }
}

class RemoteConfiguration(val value: Int, val interfaces: List<RemoteInterface>)

object UsbDescriptors {
    /** Parses a configuration descriptor, keeping only the default setting of each interface. */
    fun parseConfiguration(raw: ByteArray): RemoteConfiguration {
        fun u8(i: Int) = raw[i].toInt() and 0xFF
        fun u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
        require(raw.size >= 9 && u8(1) == 2) { "Not a configuration descriptor" }
        val interfaces = mutableListOf<RemoteInterface>()
        var current: RemoteInterface? = null
        var pos = u8(0)
        while (pos + 2 <= raw.size) {
            val len = u8(pos)
            if (len < 2 || pos + len > raw.size) break
            when (u8(pos + 1)) {
                4 -> if (len >= 9) {
                    current = if (u8(pos + 3) == 0) {
                        RemoteInterface(u8(pos + 2), u8(pos + 5), u8(pos + 6), u8(pos + 7)).also { interfaces += it }
                    } else {
                        null
                    }
                }
                5 -> if (len >= 7) current?.endpoints?.add(
                    RemoteEndpoint(u8(pos + 2), u8(pos + 3), u16(pos + 4) and 0x7FF, u8(pos + 6))
                )
                0x21 -> if (len >= 9 && current?.usbClass == 3) current.hidReportLength = u16(pos + 7)
            }
            pos += len
        }
        return RemoteConfiguration(u8(5), interfaces)
    }
}
