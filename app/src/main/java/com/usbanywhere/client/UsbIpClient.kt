package com.usbanywhere.client

import android.os.Build
import android.util.Log
import com.usbanywhere.data.TunnelState
import com.usbanywhere.data.UsbExportedDevice
import com.usbanywhere.protocol.UsbIpConstants
import com.usbanywhere.protocol.UsbIpPackets
import com.usbanywhere.client.hid.UhidDevice
import com.usbanywhere.client.urb.RemoteUsbSession
import com.usbanywhere.client.urb.RemoteUsbState
import com.usbanywhere.client.urb.UrbClient
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicBoolean

class UsbIpClient(
    private val controlPort: Int = DYNAMIC_CONTROL_PORT,
    private val presenceIntervalMs: Long = PRESENCE_INTERVAL_MS,
    private val clientNameProvider: () -> String = { defaultClientName() },
    private val controlTimeoutMs: Int = CONTROL_TIMEOUT_MS,
    private val localTunnelDetector: (String, Int) -> Boolean = ::isLocalTunnel
) {

    companion object {
        private const val TAG = "UsbIpClient"
        private const val CONNECT_TIMEOUT_MS = 3000
        private const val READ_TIMEOUT_MS = 5000
        private const val DYNAMIC_CONTROL_PORT = 3241
        private const val PRESENCE_INTERVAL_MS = 10_000L
        private const val CONTROL_TIMEOUT_MS = 1500
        private val IPV4_LITERAL = Regex("""^\d+\.\d+\.\d+\.\d+$""")

        internal fun sanitizeClientName(raw: String?): String {
            val cleaned = raw
                ?.replace('\r', ' ')
                ?.replace('\n', ' ')
                ?.replace(Regex("""\s+"""), " ")
                ?.trim()
                ?.take(64)
                ?.trim()
            return if (cleaned.isNullOrEmpty()) "Android" else cleaned
        }

        internal fun defaultClientName(): String =
            try {
                sanitizeClientName(Build.MODEL)
            } catch (_: Throwable) {
                "Android"
            }

        internal fun isLoopbackHost(host: String?): Boolean {
            val bare = host?.trim()?.removePrefix("[")?.removeSuffix("]")?.trim() ?: return false
            if (bare.isEmpty()) return false
            if (bare.equals("localhost", ignoreCase = true)) return true
            val isNumericIp = IPV4_LITERAL.matches(bare) ||
                (bare.contains(':') && bare.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' })
            if (!isNumericIp) return false
            return try {
                InetAddress.getByName(bare).isLoopbackAddress
            } catch (_: Exception) {
                false
            }
        }

        internal fun isLocalTunnel(host: String?, usbipPort: Int): Boolean =
            usbipPort != UsbIpConstants.DEFAULT_PORT && isLoopbackHost(host)
    }

    var lastError: String? = null
        private set

    @Volatile private var activeSocket: Socket? = null
    @Volatile private var attachedBusId: String? = null
    @Volatile private var attachedHost: String? = null
    @Volatile private var attachedPort: Int = UsbIpConstants.DEFAULT_PORT

    private val isExplicitDisconnect = AtomicBoolean(false)
    private var socketMonitorJob: Job? = null
    private var presenceJob: Job? = null
    @Volatile private var activePresenceSocket: Socket? = null
    private val clientScope = CoroutineScope(Dispatchers.IO)

    @Volatile private var session: RemoteUsbSession? = null
    private var sessionJob: Job? = null
    private val _remoteUsb = MutableStateFlow(RemoteUsbState())

    /** What the attached device is being used for. */
    val remoteUsb: StateFlow<RemoteUsbState> = _remoteUsb.asStateFlow()

    /** Opens an input device for the whole system; set by whoever has an Android context. */
    var openSystemInput: () -> UhidDevice? = { null }

    fun setSerialBaud(baud: Int) {
        session?.setBaud(baud)
    }

    private val _tunnelState = MutableStateFlow(TunnelState.DISCONNECTED)
    val tunnelState: StateFlow<TunnelState> = _tunnelState.asStateFlow()

    /**
     * Connects to remote USB/IP server and retrieves the list of exported devices.
     */
    suspend fun listRemoteDevices(
        host: String,
        port: Int = UsbIpConstants.DEFAULT_PORT
    ): List<UsbExportedDevice> =
        withContext(Dispatchers.IO) {
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = READ_TIMEOUT_MS

                val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))

                // Send OP_REQ_DEVLIST
                output.writeShort(UsbIpConstants.USBIP_VERSION)
                output.writeShort(UsbIpConstants.OP_REQ_DEVLIST.toInt())
                output.writeInt(UsbIpConstants.USBIP_STATUS_OK)
                output.flush()

                // Read OP_REP_DEVLIST
                val version = input.readShort()
                val opcode = input.readShort()
                val status = input.readInt()

                val exported = if (version.toInt() == UsbIpConstants.USBIP_VERSION &&
                    opcode == UsbIpConstants.OP_REP_DEVLIST &&
                    status == UsbIpConstants.USBIP_STATUS_OK
                ) {
                    val devices = UsbIpPackets.readRepDevlist(input)
                    Log.i(TAG, "Retrieved ${devices.size} devices from $host:$port")
                    devices.toMutableList()
                } else {
                    Log.w(TAG, "Invalid response from $host: ver=$version, op=$opcode, status=$status")
                    mutableListOf()
                }
                val dynamic = queryDynamicInventory(host, port)
                for (dyn in dynamic.devices) {
                    if (exported.none { it.busId == dyn.busId }) {
                        exported.add(dyn)
                    }
                }
                DescriptorNames.apply(exported, dynamic.descriptorNames)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to list devices from $host:$port: ${e.message}")
                val dynamic = queryDynamicInventory(host, port)
                DescriptorNames.apply(dynamic.devices, dynamic.descriptorNames)
            } finally {
                try { socket.close() } catch (_: Exception) {}
            }
        }

    private class DynamicInventory(
        val devices: List<UsbExportedDevice>,
        val descriptorNames: Map<String, DescriptorName>
    )

    private fun queryDynamicInventory(host: String, usbipPort: Int): DynamicInventory {
        val result = mutableListOf<UsbExportedDevice>()
        var descriptorNames: Map<String, DescriptorName> = emptyMap()
        if (localTunnelDetector(host, usbipPort)) {
            return DynamicInventory(result, descriptorNames)
        }
        val sock = Socket()
        try {
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, controlPort), 1200)
            sock.soTimeout = 1500
            val out = sock.getOutputStream()
            out.write("LIST\n".toByteArray(Charsets.UTF_8))
            out.flush()
            val jsonStr = sock.getInputStream().bufferedReader(Charsets.UTF_8).readText().trim()
            if (jsonStr.isNotEmpty()) {
                val root = org.json.JSONObject(jsonStr)
                // Optional iManufacturer/iProduct names (newer servers); a naming fallback only.
                descriptorNames = try { DescriptorNames.parse(root) } catch (_: Exception) { emptyMap() }
                val arr = root.optJSONArray("devices")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val busId = obj.optString("busid", "")
                        if (busId.isBlank()) continue
                        val vid = obj.optString("vid", "0000").toIntOrNull(16) ?: 0
                        val pid = obj.optString("pid", "0000").toIntOrNull(16) ?: 0
                        val desc = obj.optString("description", "USB Device")
                        val shared = obj.optBoolean("shared", false)
                        val busNum = busId.substringBefore("-", "1").toIntOrNull() ?: 1
                        result.add(
                            UsbExportedDevice(
                                busId = busId,
                                path = "/sys/bus/usb/devices/$busId",
                                busNum = busNum,
                                devNum = i + 1,
                                speed = 3,
                                vendorId = vid,
                                productId = pid,
                                deviceClass = 0,
                                deviceSubclass = 0,
                                deviceProtocol = 0,
                                interfaces = emptyList(),
                                productName = desc,
                                isShared = shared
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Dynamic inventory query on $host:$controlPort skipped: ${e.message}")
        } finally {
            try { sock.close() } catch (_: Exception) {}
        }
        return DynamicInventory(result, descriptorNames)
    }

    private fun tryDynamicBind(host: String, usbipPort: Int, busId: String): Boolean {
        if (localTunnelDetector(host, usbipPort)) {
            return true
        }
        val sock = Socket()
        try {
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, controlPort), 1500)
            sock.soTimeout = 2500
            val out = sock.getOutputStream()
            out.write("BIND $busId\n".toByteArray(Charsets.UTF_8))
            out.flush()
            val resp = sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine()?.trim() ?: ""
            if (resp.contains("\"DENIED\"", ignoreCase = true)) {
                lastError = try {
                    org.json.JSONObject(resp).optString("message", "Denied by host policy")
                } catch (_: Exception) {
                    "Denied by host policy"
                }
                return false
            }
            if (resp.contains("\"OK\"", ignoreCase = true)) {
                Thread.sleep(150)
            }
        } catch (_: Exception) {
            // Legacy server without TCP 3241
        } finally {
            try { sock.close() } catch (_: Exception) {}
        }
        return true
    }

    private fun tryDynamicUnbind(host: String, usbipPort: Int, busId: String) {
        if (host.isBlank() || busId.isBlank() || localTunnelDetector(host, usbipPort)) return
        val sock = Socket()
        try {
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, controlPort), 700)
            sock.soTimeout = 1500
            val out = sock.getOutputStream()
            out.write("UNBIND $busId\n".toByteArray(Charsets.UTF_8))
            out.flush()
            sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
        } catch (_: Exception) {
            // Best-effort instant server release; auto-unbind daemon handles fallback
        } finally {
            try { sock.close() } catch (_: Exception) {}
        }
    }

    /**
     * Attaches a remote USB device using OP_REQ_IMPORT.
     */
    suspend fun attachRemoteDevice(
        host: String,
        port: Int = UsbIpConstants.DEFAULT_PORT,
        busId: String,
        onAttached: (UsbExportedDevice) -> Unit,
        onUnexpectedDisconnect: () -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        disconnect()
        lastError = null
        isExplicitDisconnect.set(false)
        _tunnelState.value = TunnelState.CONNECTING

        if (!tryDynamicBind(host, port, busId)) {
            _tunnelState.value = TunnelState.DISCONNECTED
            return@withContext false
        }

        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.receiveBufferSize = 65536
            socket.sendBufferSize = 65536
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)

            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))

            // Send OP_REQ_IMPORT
            output.writeShort(UsbIpConstants.USBIP_VERSION)
            output.writeShort(UsbIpConstants.OP_REQ_IMPORT.toInt())
            output.writeInt(UsbIpConstants.USBIP_STATUS_OK)
            UsbIpPackets.writeFixedString(output, busId, UsbIpConstants.SYSFS_BUSID_SIZE)
            output.flush()

            // Read OP_REP_IMPORT
            val version = input.readShort()
            val opcode = input.readShort()
            val status = input.readInt()

            if (version.toInt() == UsbIpConstants.USBIP_VERSION &&
                opcode == UsbIpConstants.OP_REP_IMPORT &&
                status == UsbIpConstants.USBIP_STATUS_OK
            ) {
                val path = UsbIpPackets.readFixedString(input, UsbIpConstants.SYSFS_PATH_MAX)
                val retBusId = UsbIpPackets.readFixedString(input, UsbIpConstants.SYSFS_BUSID_SIZE)
                val busNum = input.readInt()
                val devNum = input.readInt()
                val speed = input.readInt()
                val vendorId = input.readUnsignedShort()
                val productId = input.readUnsignedShort()
                val bcdDevice = input.readUnsignedShort()
                val deviceClass = input.readUnsignedByte()
                val deviceSubclass = input.readUnsignedByte()
                val deviceProtocol = input.readUnsignedByte()
                val configValue = input.readUnsignedByte()
                val numConfigs = input.readUnsignedByte()
                val numInterfaces = input.readUnsignedByte()

                val dev = UsbExportedDevice(
                    busId = retBusId,
                    path = path,
                    busNum = busNum,
                    devNum = devNum,
                    speed = speed,
                    vendorId = vendorId,
                    productId = productId,
                    bcdDevice = bcdDevice,
                    deviceClass = deviceClass,
                    deviceSubclass = deviceSubclass,
                    deviceProtocol = deviceProtocol,
                    configurationValue = configValue,
                    numConfigurations = numConfigs,
                    interfaces = emptyList(),
                    isAttached = true
                )

                this@UsbIpClient.activeSocket = socket
                this@UsbIpClient.attachedBusId = busId
                this@UsbIpClient.attachedHost = host
                this@UsbIpClient.attachedPort = port
                _tunnelState.value = TunnelState.ACTIVE

                onAttached(dev)
                Log.i(TAG, "Successfully attached remote device $busId ($vendorId:$productId)")

                val urbs = UrbClient(input, output, (busNum shl 16) or devNum, clientScope)
                startSocketMonitor(socket, urbs, onUnexpectedDisconnect)
                startSession(urbs, dev)
                startPresenceHeartbeat(socket, host, port)
                true
            } else {
                Log.w(TAG, "Attach failed with status: $status")
                _tunnelState.value = TunnelState.DISCONNECTED
                try { socket.close() } catch (_: Exception) {}
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Attach exception for $host:$busId: ${e.message}")
            _tunnelState.value = TunnelState.DISCONNECTED
            try { socket.close() } catch (_: Exception) {}
            false
        }
    }

    private fun startSocketMonitor(
        socket: Socket,
        urbs: UrbClient,
        onUnexpectedDisconnect: () -> Unit
    ) {
        socketMonitorJob?.cancel()
        socketMonitorJob = clientScope.launch {
            try {
                urbs.readLoop()
                Log.w(TAG, "Remote host closed connection for $attachedBusId")
            } catch (e: SocketException) {
                Log.d(TAG, "SocketException in monitor: ${e.message}")
            } catch (e: Exception) {
                Log.d(TAG, "Monitor exception: ${e.message}")
            } finally {
                if (activeSocket === socket) {
                    stopPresenceHeartbeat()
                    stopSession()
                }
                if (!isExplicitDisconnect.get() && activeSocket === socket && _tunnelState.value == TunnelState.ACTIVE) {
                    Log.w(TAG, "Triggering unexpected disconnect callback")
                    onUnexpectedDisconnect()
                }
            }
        }
    }

    private fun sendPresencePoll(host: String, usbipPort: Int) {
        if (host.isBlank() || localTunnelDetector(host, usbipPort)) return
        val sock = Socket()
        try {
            activePresenceSocket = sock
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, controlPort), controlTimeoutMs)
            sock.soTimeout = controlTimeoutMs
            val name = sanitizeClientName(clientNameProvider())
            val out = sock.getOutputStream()
            out.write("POLL_REQUESTS $name\n".toByteArray(Charsets.UTF_8))
            out.flush()
            sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine()
        } catch (e: Exception) {
            Log.d(TAG, "Presence poll to $host:$controlPort skipped: ${e.message}")
        } finally {
            if (activePresenceSocket === sock) {
                activePresenceSocket = null
            }
            try { sock.close() } catch (_: Exception) {}
        }
    }

    private fun startPresenceHeartbeat(socket: Socket, host: String, port: Int) {
        stopPresenceHeartbeat()
        if (localTunnelDetector(host, port)) return
        presenceJob = clientScope.launch {
            while (isActive && !socket.isClosed && activeSocket === socket && _tunnelState.value == TunnelState.ACTIVE) {
                delay(presenceIntervalMs)
                if (!isActive || socket.isClosed || activeSocket !== socket || _tunnelState.value != TunnelState.ACTIVE) {
                    break
                }
                sendPresencePoll(host, port)
            }
        }
    }

    private fun stopPresenceHeartbeat() {
        presenceJob?.cancel()
        presenceJob = null
        val sock = activePresenceSocket
        activePresenceSocket = null
        if (sock != null) {
            try { sock.close() } catch (_: Exception) {}
        }
    }

    fun stopSocketMonitor() {
        stopPresenceHeartbeat()
        socketMonitorJob?.cancel()
        socketMonitorJob = null
    }

    private fun startSession(urbs: UrbClient, dev: UsbExportedDevice) {
        val job = SupervisorJob()
        val scope = CoroutineScope(Dispatchers.IO + job)
        val s = RemoteUsbSession(
            urbs, dev.busId, dev.vendorId, dev.productId, dev.bcdDevice, dev.displayName, scope, openSystemInput
        )
        session = s
        sessionJob = job
        scope.launch { s.state.collect { if (session === s) _remoteUsb.value = it } }
        scope.launch { s.start() }
    }

    private fun stopSession() {
        sessionJob?.cancel()
        sessionJob = null
        session?.close()
        session = null
        _remoteUsb.value = RemoteUsbState()
    }

    fun setTunnelState(state: TunnelState) {
        _tunnelState.value = state
    }

    fun disconnect() {
        val prevHost = attachedHost
        val prevBusId = attachedBusId
        val prevPort = attachedPort
        isExplicitDisconnect.set(true)
        stopPresenceHeartbeat()
        stopSession()
        stopSocketMonitor()
        try {
            activeSocket?.close()
        } catch (_: Exception) {}
        activeSocket = null
        attachedBusId = null
        attachedHost = null
        attachedPort = UsbIpConstants.DEFAULT_PORT
        _tunnelState.value = TunnelState.DISCONNECTED

        if (!prevHost.isNullOrBlank() && !prevBusId.isNullOrBlank()) {
            clientScope.launch {
                tryDynamicUnbind(prevHost, prevPort, prevBusId)
            }
        }
    }

    fun isConnected(): Boolean = activeSocket?.isConnected == true && activeSocket?.isClosed == false
}
