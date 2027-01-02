package com.usbanywhere.client.urb

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The USB serial adapters used by printers, CNC controllers, microcontrollers and radios (always 8N1). */
enum class SerialChip { CDC_ACM, FTDI, CP210X, CH340 }

class SerialPort(
    private val usb: UrbClient,
    private val chip: SerialChip,
    private val dataInterface: RemoteInterface,
    private val controlInterface: Int,
    private val bcdDevice: Int,
    private val interfaceCount: Int
) {
    private val inEndpoint = requireNotNull(dataInterface.bulk(true))
    private val outEndpoint = requireNotNull(dataInterface.bulk(false))
    private val ftdiPort = if (interfaceCount > 1) dataInterface.number + 1 else 0

    suspend fun open(baud: Int) {
        when (chip) {
            SerialChip.CDC_ACM -> Unit
            SerialChip.FTDI -> {
                usb.control(0x40, 0, 0, ftdiPort)
                usb.control(0x40, 4, 0x0008, ftdiPort)
            }
            SerialChip.CP210X -> usb.control(0x41, 0x00, 1, controlInterface)
            SerialChip.CH340 -> {
                usb.control(0xC0, 0x5F, 0, 0, length = 2)
                usb.control(0x40, 0xA1, 0, 0)
            }
        }
        setBaud(baud)
        setLines(true)
    }

    suspend fun setBaud(baud: Int) {
        require(baud in 50..12_000_000) { "Invalid baud rate" }
        when (chip) {
            SerialChip.CDC_ACM -> usb.control(0x21, 0x20, 0, controlInterface, le32(baud) + byteArrayOf(0, 0, 8))
            SerialChip.FTDI -> {
                val divisor = ftdiDivisor(baud, isHighSpeedFtdi(bcdDevice))
                val high = divisor ushr 16
                usb.control(0x40, 3, divisor and 0xFFFF, if (ftdiPort > 0) (high shl 8) or ftdiPort else high)
            }
            SerialChip.CP210X -> {
                usb.control(0x41, 0x1E, 0, controlInterface, le32(baud))
                usb.control(0x41, 0x03, 0x0800, controlInterface)
            }
            SerialChip.CH340 -> {
                usb.control(0x40, 0x9A, 0x1312, ch340Divisor(baud) or 0x80)
                usb.control(0x40, 0x9A, 0x2518, 0xC3)
            }
        }
    }

    /** DTR and RTS, which many boards use to know that a program opened the port. */
    suspend fun setLines(on: Boolean) {
        when (chip) {
            SerialChip.CDC_ACM -> try {
                usb.control(0x21, 0x22, if (on) 3 else 0, controlInterface)
            } catch (_: UsbTransferException) {
                // Optional in the CDC specification.
            }
            SerialChip.FTDI -> {
                usb.control(0x40, 1, if (on) 0x0101 else 0x0100, ftdiPort)
                usb.control(0x40, 1, if (on) 0x0202 else 0x0200, ftdiPort)
            }
            SerialChip.CP210X -> usb.control(0x41, 0x07, if (on) 0x0303 else 0x0300, controlInterface)
            SerialChip.CH340 -> usb.control(0x40, 0xA4, (if (on) 0x60 else 0).inv() and 0xFFFF, 0)
        }
    }

    suspend fun write(data: ByteArray) = usb.bulkOut(outEndpoint.address, data)

    suspend fun read(onData: suspend (ByteArray) -> Unit) {
        val packet = inEndpoint.maxPacket.coerceAtLeast(8)
        // These chips hold very few bytes, so several transfers must always be waiting.
        usb.readStream(inEndpoint.address, packet * (512 / packet).coerceAtLeast(1), READ_DEPTH) { raw ->
            val data = if (chip == SerialChip.FTDI) stripFtdiStatus(raw, packet) else raw
            if (data.isNotEmpty()) onData(data)
        }
    }

    companion object {
        private const val READ_DEPTH = 8

        /** Recognises the chip from its identity; standard CDC ports are recognised by class. */
        fun detect(vendorId: Int, productId: Int, iface: RemoteInterface): SerialChip? {
            if (iface.bulk(true) == null || iface.bulk(false) == null) return null
            if (iface.usbClass == 0x0A) return SerialChip.CDC_ACM
            if (iface.usbClass != 0xFF) return null
            return when (vendorId) {
                0x0403 -> SerialChip.FTDI
                0x10C4 -> if (productId in CP210X_IDS) SerialChip.CP210X else null
                0x1A86 -> if (productId in CH340_IDS) SerialChip.CH340 else null
                0x4348 -> if (productId == 0x5523) SerialChip.CH340 else null
                else -> null
            }
        }

        private val CP210X_IDS = setOf(0xEA60, 0xEA61, 0xEA63, 0xEA70, 0xEA71, 0xEA7A, 0xEA7B, 0xEA80)
        private val CH340_IDS = setOf(0x7523, 0x7522, 0x5523)

        fun isHighSpeedFtdi(bcdDevice: Int) = bcdDevice in setOf(0x0700, 0x0800, 0x0900)

        fun ftdiDivisor(baud: Int, highSpeed: Boolean): Int {
            val fraction = intArrayOf(0, 3, 2, 4, 1, 5, 6, 7)
            val fast = highSpeed && baud >= 1200
            val eighths = if (fast) (960_000_000L + baud * 5L) / (baud * 10L) else (48_000_000L + baud) / (baud * 2L)
            var divisor = ((eighths ushr 3) or (fraction[(eighths and 7).toInt()].toLong() shl 14)).toInt()
            if (divisor == 1) divisor = 0 else if (divisor == 0x4001) divisor = 1
            return if (fast) divisor or 0x00020000 else divisor
        }

        fun ch340Divisor(baud: Int): Int {
            val clock = 48_000_000
            fun div(ps: Int, fact: Int) = 1 shl (12 - 3 * ps - fact)
            val speed = baud.coerceIn(46, 2_000_000)
            var ps = 3
            while (ps > 0 && speed <= clock / (div(ps, 1) * 512)) ps--
            var fact = 1
            var clkDiv = div(ps, fact)
            var d = clock / (clkDiv * speed)
            if (d < 9 || d > 255) {
                d /= 2; clkDiv *= 2; fact = 0
            }
            d = d.coerceAtLeast(2)
            if (16L * clock / (clkDiv * d) - 16L * speed >= 16L * speed - 16L * clock / (clkDiv * (d + 1))) d++
            if (fact == 1 && d % 2 == 0) {
                d /= 2; fact = 0
            }
            return ((0x100 - d) shl 8) or (fact shl 2) or ps
        }

        /** FTDI chips start every packet with two status bytes. */
        fun stripFtdiStatus(raw: ByteArray, packet: Int): ByteArray {
            var size = 0
            val out = ByteArray(raw.size)
            for (from in raw.indices step packet) {
                val n = minOf(packet, raw.size - from) - 2
                if (n > 0) {
                    raw.copyInto(out, size, from + 2, from + 2 + n)
                    size += n
                }
            }
            return out.copyOf(size)
        }

        private fun le32(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    }
}
