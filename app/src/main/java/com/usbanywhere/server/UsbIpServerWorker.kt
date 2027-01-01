package com.usbanywhere.server

import android.hardware.usb.UsbDeviceConnection
import android.util.Log
import com.usbanywhere.protocol.UsbIpConstants
import com.usbanywhere.protocol.UsbIpPackets
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.net.Socket
import java.net.SocketException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ActiveBusSessionRegistry {
    private data class Entry(val sessionId: String, val closeForTakeover: () -> Unit)
    private val active = ConcurrentHashMap<String, Entry>()

    fun registerOrTakeover(busId: String, sessionId: String, closeForTakeover: () -> Unit): Boolean {
        val next = Entry(sessionId, closeForTakeover)
        val prev = active.put(busId, next)
        if (prev != null && prev.sessionId != sessionId) {
            try { prev.closeForTakeover() } catch (_: Exception) {}
            return true
        }
        return false
    }

    fun release(busId: String, sessionId: String): Boolean {
        return active.entries.removeIf { it.key == busId && it.value.sessionId == sessionId }
    }

    fun clearAll(): Int {
        val snapshot = active.values.toList()
        active.clear()
        var closed = 0
        for (entry in snapshot) {
            try {
                entry.closeForTakeover()
            } catch (_: Exception) {}
            closed++
        }
        return closed
    }
}

class UsbIpServerWorker(
    private val socket: Socket,
    private val hostManager: UsbHostManager,
    private val onPacketTransferred: (packets: Long, bytes: Long) -> Unit,
    private val onClientDisconnected: (worker: UsbIpServerWorker) -> Unit,
    private val sessionRegistry: ActiveBusSessionRegistry = ActiveBusSessionRegistry()
) : com.usbanywhere.security.PeerWorker {

    companion object {
        private const val TAG = "UsbIpServerWorker"
        private const val MAX_ISO_PACKETS = 1024

        fun isValidIsoPacketCount(numPackets: Int): Boolean =
            numPackets == 0 || numPackets == -1 || numPackets in 1..MAX_ISO_PACKETS
    }

    @Volatile
    private var isRunning = true
    private val closeLock = Any()
    @Volatile
    private var attachedBusId: String? = null
    @Volatile
    private var attachedConnection: UsbDeviceConnection? = null
    private val sessionId = UUID.randomUUID().toString()

    override fun run() {
        try {
            // Low-latency esports tuning: disable Nagle's algorithm & enable TCP keepalive
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.receiveBufferSize = 65536
            socket.sendBufferSize = 65536

            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            val clientIp = socket.inetAddress?.hostAddress ?: "unknown"

            while (isRunning && !socket.isClosed) {
                val headerCode = try {
                    input.readShort()
                } catch (_: EOFException) {
                    break
                } catch (_: SocketException) {
                    break
                }

                if (headerCode.toInt() == UsbIpConstants.USBIP_VERSION) {
                    // Handshake Management Phase
                    val opCode = input.readShort()
                    val status = input.readInt()

                    when (opCode) {
                        UsbIpConstants.OP_REQ_DEVLIST -> {
                            Log.i(TAG, "Client $clientIp requested device list")
                            val sharedDevs = hostManager.connectedDevices.value.filter { hostManager.isExportAllowed(it.busId) }
                            UsbIpPackets.writeRepDevlist(output, sharedDevs)
                        }
                        UsbIpConstants.OP_REQ_IMPORT -> {
                            val busId = UsbIpPackets.readFixedString(input, UsbIpConstants.SYSFS_BUSID_SIZE)
                            Log.i(TAG, "Client ${socket.inetAddress} requested attach of device $busId")

                            val dev = hostManager.connectedDevices.value.find { it.busId == busId }
                            val allowed = dev != null && hostManager.isExportAllowed(busId)
                            val tookOver = if (allowed) {
                                sessionRegistry.registerOrTakeover(busId, sessionId) { close() }
                            } else {
                                false
                            }
                            if (tookOver) {
                                Log.i(TAG, "Took over stale session for $busId")
                                try { Thread.sleep(120) } catch (_: InterruptedException) {}
                            }
                            val stillRunning = synchronized(closeLock) { isRunning }
                            if (!stillRunning) {
                                sessionRegistry.release(busId, sessionId)
                                break
                            }
                            // Enforce export and handoff policy: only devices allowed right now may be imported
                            val conn = if (allowed) hostManager.openDevice(busId, forceReopen = tookOver) else null

                            if (conn != null && dev != null) {
                                val registered = synchronized(closeLock) {
                                    if (!isRunning) {
                                        false
                                    } else {
                                        attachedBusId = busId
                                        attachedConnection = conn
                                        true
                                    }
                                }
                                if (!registered) {
                                    val wasOwner = sessionRegistry.release(busId, sessionId)
                                    if (wasOwner) {
                                        hostManager.closeDevice(busId, conn)
                                    }
                                    break
                                }
                                dev.isAttached = true
                                val refined = hostManager.refineDevice(busId, conn) ?: dev
                                UsbIpPackets.writeRepImport(output, UsbIpConstants.USBIP_STATUS_OK, refined)
                                Log.i(TAG, "Device $busId attached successfully, entering streaming loop")
                                streamUrbs(input, output, busId, conn)
                                break // Streaming finished or disconnected
                            } else {
                                sessionRegistry.release(busId, sessionId)
                                Log.w(TAG, "Failed to attach device $busId (no permission or device missing)")
                                UsbIpPackets.writeRepImport(output, UsbIpConstants.USBIP_STATUS_ERROR, null)
                            }
                        }
                        else -> {
                            Log.w(TAG, "Unknown management opcode: 0x${Integer.toHexString(opCode.toInt())}")
                        }
                    }
                } else {
                    Log.w(TAG, "Invalid protocol version: 0x${Integer.toHexString(headerCode.toInt())}")
                    break
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Session ended for ${socket.inetAddress}: ${e.message}")
        } finally {
            close()
        }
    }

    private fun streamUrbs(
        input: DataInputStream,
        output: DataOutputStream,
        busId: String,
        connection: UsbDeviceConnection
    ) {
        val session = UrbSession(
            busId = busId,
            connection = connection,
            hostManager = hostManager,
            output = output,
            onPacketTransferred = onPacketTransferred,
            onFatal = { try { socket.close() } catch (_: Exception) {} }
        )

        try {
            while (isRunning && !socket.isClosed) {
                val cmdCode = try {
                    input.readInt()
                } catch (_: EOFException) {
                    break
                } catch (_: SocketException) {
                    break
                }

                when (cmdCode) {
                    UsbIpConstants.USBIP_CMD_SUBMIT -> {
                        val frame = try {
                            com.usbanywhere.protocol.UsbIpUrb.readCmdSubmitFrame(input, cmdCode)
                        } catch (e: Exception) {
                            Log.w(TAG, "URB submit rejected: ${e.message}")
                            break
                        }
                        session.submit(frame.cmd, frame.outPayload, frame.isoDescriptors)
                    }
                    UsbIpConstants.USBIP_CMD_UNLINK -> {
                        val seqNum = input.readInt()
                        input.readInt() // devid
                        input.readInt() // direction
                        input.readInt() // ep
                        val unlinkSeqNum = input.readInt()
                        val padding = ByteArray(24)
                        input.readFully(padding)
                        session.unlink(seqNum, unlinkSeqNum)
                    }
                    else -> {
                        Log.w(TAG, "Unknown URB command code: 0x${Integer.toHexString(cmdCode)}")
                        break
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Streaming loop closed: ${e.message}")
        } finally {
            session.close()
        }
    }

    override fun close() {
        val busIdToRelease: String?
        val connToClose: UsbDeviceConnection?
        synchronized(closeLock) {
            isRunning = false
            busIdToRelease = attachedBusId
            connToClose = attachedConnection
            attachedBusId = null
            attachedConnection = null
        }
        if (busIdToRelease != null) {
            sessionRegistry.release(busIdToRelease, sessionId)
            val closed = hostManager.closeDevice(busIdToRelease, connToClose)
            if (closed) {
                hostManager.connectedDevices.value.find { it.busId == busIdToRelease }?.isAttached = false
            }
        }
        try { socket.close() } catch (_: Exception) {}
        onClientDisconnected(this)
    }
}
