package com.usbanywhere.server

import com.usbanywhere.BuildConfig
import com.usbanywhere.R
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.usbanywhere.MainActivity
import com.usbanywhere.data.ServerRuntimeStats
import com.usbanywhere.protocol.UsbIpConstants
import com.usbanywhere.security.AndroidServerIdentityStore
import com.usbanywhere.security.PinFormatter
import com.usbanywhere.security.SecureTlsUsbServer
import com.usbanywhere.security.TlsSocketFactoryHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

class UsbIpServerService : Service() {

    companion object {
        private const val TAG = "UsbIpServerService"
        private const val CHANNEL_ID = "usbanywhere_server_channel"
        private const val NOTIFICATION_ID = 3240
        private const val DISCOVERY_PORT = 3241
        private val BUSID_REGEX = Regex("^\\d+-[\\d.]+$")

        internal fun isValidBusId(busId: String?): Boolean =
            !busId.isNullOrBlank() && BUSID_REGEX.matches(busId.trim())
        private const val PROBE_MESSAGE = "USBANYWHERE_DISCOVERY_PROBE"
        private const val NSD_SERVICE_TYPE = "_usbanywhere._tcp"

        const val ACTION_START = "com.usbanywhere.server.START"
        const val ACTION_STOP  = "com.usbanywhere.server.STOP"
        const val ACTION_RESTART = "com.usbanywhere.server.RESTART"
        const val ACTION_DISCONNECT_CLIENTS = "com.usbanywhere.server.DISCONNECT_CLIENTS"
        const val ACTION_DISCONNECT_PIN = "com.usbanywhere.server.DISCONNECT_PIN"
        const val EXTRA_PIN = "extra_pin"

        fun hasAudioClassDevice(devices: List<com.usbanywhere.data.UsbExportedDevice>): Boolean =
            devices.any { it.deviceClass == 0x01 || it.interfaces.any { i -> i.interfaceClass == 0x01 } }

        private val _serverStats = MutableStateFlow(ServerRuntimeStats())
        val serverStats: StateFlow<ServerRuntimeStats> = _serverStats.asStateFlow()

        val hostManagerInstance: UsbHostManager?
            get() = hostManager

        @Volatile private var hostManager: UsbHostManager? = null

        fun startService(context: Context) {
            val intent = Intent(context, UsbIpServerService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context, UsbIpServerService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun restartService(context: Context) {
            val intent = Intent(context, UsbIpServerService::class.java).apply {
                action = ACTION_RESTART
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun disconnectAllClients(context: Context) {
            val intent = Intent(context, UsbIpServerService::class.java).apply {
                action = ACTION_DISCONNECT_CLIENTS
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {}
        }

        fun disconnectClientPin(context: Context, pin: String) {
            val intent = Intent(context, UsbIpServerService::class.java).apply {
                action = ACTION_DISCONNECT_PIN
                putExtra(EXTRA_PIN, pin)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {}
        }
    }

    private var serverSocket: ServerSocket? = null
    private var secureTlsServer: SecureTlsUsbServer? = null
    private var acceptJob: Job? = null
    private var statsJob: Job? = null
    private var udpResponderJob: Job? = null
    private var udpResponderSocket: DatagramSocket? = null
    private var tcpControlJob: Job? = null
    private var tcpControlSocket: ServerSocket? = null

    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null

    private val serviceScope = CoroutineScope(Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    @Volatile
    private var stopping: Boolean = false

    private val lockSync = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    private var backgroundPolicy: BackgroundSessionPolicy? = null
    private val notificationTracker = ServerNotificationTracker()
    private var wifiLock: WifiManager.WifiLock? = null

    private val activeWorkers = CopyOnWriteArrayList<UsbIpServerWorker>()
    private val sessionRegistry = ActiveBusSessionRegistry()
    private val totalPackets = AtomicLong(0)
    private val totalBytes = AtomicLong(0)
    private var lastPacketCount = 0L
    private var lastStatsTimestamp = System.currentTimeMillis()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(com.usbanywhere.data.AppLanguage.wrap(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        hostManager = UsbHostManager.get(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopping = true
                serviceScope.launch(Dispatchers.IO) {
                    lifecycleMutex.withLock {
                        stopServerSuspended(releaseWakeAndNotif = true)
                    }
                    withContext(Dispatchers.Main) {
                        stopSelf()
                    }
                }
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT_CLIENTS -> {
                disconnectClients()
                return START_STICKY
            }
            ACTION_DISCONNECT_PIN -> {
                val pin = intent.getStringExtra(EXTRA_PIN)
                if (!pin.isNullOrBlank()) {
                    serviceScope.launch(Dispatchers.IO) {
                        secureTlsServer?.disconnectPin(pin)
                        updateClientCount()
                    }
                }
                return START_STICKY
            }
            ACTION_RESTART -> {
                stopping = false
                startForegroundNotification()
                acquireLocks()
                serviceScope.launch(Dispatchers.IO) {
                    lifecycleMutex.withLock {
                        stopServerSuspended(releaseWakeAndNotif = false)
                        startServer()
                    }
                }
            }
            ACTION_START, null -> {
                stopping = false
                startForegroundNotification()
                acquireLocks()
                serviceScope.launch(Dispatchers.IO) {
                    lifecycleMutex.withLock {
                        startServer()
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        stopServer()
        releaseLocks()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_description)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun notificationText(activePort: Int, activeClients: Int): String =
        if (activeClients > 0) {
            getString(R.string.notif_server_active_clients_text, activePort, activeClients)
        } else {
            getString(R.string.notif_server_active_text, activePort)
        }

    private fun buildNotification(text: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, UsbIpServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_server_active_title))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(android.R.drawable.ic_media_pause, getString(R.string.notif_action_stop), stopPendingIntent)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun startForegroundNotification() {
        val activePort = if (AndroidServerIdentityStore(applicationContext).isSecureOnlyEnabled()) {
            TlsSocketFactoryHelper.TLS_PORT
        } else {
            com.usbanywhere.data.AppPreferences.getServerPort(applicationContext)
        }

        val text = notificationText(activePort, activeWorkers.size)
        val notification = buildNotification(text)
        val notificationsEnabled = getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true
        notificationTracker.markInitial(text, notificationsEnabled)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun refreshWakeLockLocked() {
        val lock = wakeLock ?: return
        val timeout = backgroundPolicy?.nextWakeLockTimeoutMs(
            nowElapsedMs = SystemClock.elapsedRealtime(),
            extendedEnabled = com.usbanywhere.data.AppPreferences.isExtendedBackgroundSharing(applicationContext),
            currentlyHeld = lock.isHeld
        ) ?: return
        runCatching {
            if (timeout > 0L) {
                lock.acquire(timeout)
            } else if (lock.isHeld) {
                lock.release()
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to update wake lock: ${e.message}")
        }
    }

    private fun refreshWakeLock() {
        if (stopping) return
        synchronized(lockSync) {
            refreshWakeLockLocked()
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun refreshNotificationIfNeeded(activePort: Int, activeClients: Int) {
        if (stopping || activePort <= 0) return
        val text = notificationText(activePort, activeClients)
        notificationTracker.refreshIfNeeded(
            text = text,
            areNotificationsEnabled = {
                getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true
            },
            post = { updatedText ->
                val manager = getSystemService(NotificationManager::class.java)
                if (manager == null) {
                    false
                } else {
                    runCatching {
                        manager.notify(NOTIFICATION_ID, buildNotification(updatedText))
                        true
                    }.onFailure { e ->
                        Log.w(TAG, "Failed to refresh notification: ${e.message}")
                    }.getOrDefault(false)
                }
            },
            shouldCommit = { !stopping }
        )
    }

    private fun acquireLocks() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            synchronized(lockSync) {
                val oldWake = wakeLock
                val oldWifi = wifiLock

                val newWake = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "USBAnywhere::ServerWakeLock").apply {
                    setReferenceCounted(false)
                }
                wakeLock = newWake
                backgroundPolicy = BackgroundSessionPolicy(SystemClock.elapsedRealtime())
                refreshWakeLockLocked()

                val newWifi = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "USBAnywhere::ServerWifiLock").apply {
                    acquire()
                }
                wifiLock = newWifi

                if (oldWake !== newWake) {
                    runCatching { oldWake?.let { if (it.isHeld) it.release() } }
                }
                if (oldWifi !== newWifi) {
                    runCatching { oldWifi?.let { if (it.isHeld) it.release() } }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to acquire locks: ${e.message}")
        }
    }

    private fun releaseLocks() {
        try {
            synchronized(lockSync) {
                backgroundPolicy = null
                notificationTracker.reset()
                wakeLock?.let { if (it.isHeld) it.release() }
                wakeLock = null
                wifiLock?.let { if (it.isHeld) it.release() }
                wifiLock = null
            }
        } catch (_: Exception) {}
    }

    private fun resolveBindInetAddress(): java.net.InetAddress? {
        val raw = com.usbanywhere.data.AppPreferences.getBindAddress(applicationContext).trim()
        if (raw.isEmpty() || raw == "0.0.0.0") return null
        return try {
            java.net.InetAddress.getByName(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun openBoundServerSocket(port: Int, bindAddr: java.net.InetAddress?): ServerSocket {
        if (bindAddr == null) return ServerSocket(port)
        return try {
            ServerSocket(port, 50, bindAddr)
        } catch (e: Exception) {
            Log.w(TAG, "Bind to ${bindAddr.hostAddress}:$port failed (${e.message}), falling back to 0.0.0.0:$port")
            ServerSocket(port)
        }
    }

    private fun applyNativeTcpKeepAlive(socket: Socket) {
        val applied = NativeUsbfsBridge.configureTcpKeepAlive(socket)
        if (applied) {
            Log.d(TAG, "Configured native TCP keepalive (${NativeUsbfsBridge.DEFAULT_KEEPALIVE_IDLE_SEC}s/${NativeUsbfsBridge.DEFAULT_KEEPALIVE_INTERVAL_SEC}s x${NativeUsbfsBridge.DEFAULT_KEEPALIVE_PROBE_COUNT})")
        } else {
            Log.d(TAG, "Using default system TCP keepalive settings")
        }
    }

    private fun startServer() {
        if (stopping || (serverSocket != null && !serverSocket!!.isClosed) || secureTlsServer != null) return

        val identityStore = AndroidServerIdentityStore(applicationContext)
        if (identityStore.isSecureOnlyEnabled()) {
            acceptJob = serviceScope.launch {
                try {
                    val identity = identityStore.getOrCreateIdentity()
                    val bindAddr = resolveBindInetAddress()
                    val tlsPort = TlsSocketFactoryHelper.TLS_PORT
                    val localIp = bindAddr?.hostAddress ?: getLocalIpAddress()
                    val server = SecureTlsUsbServer(
                        identity = identity,
                        approvedPinsProvider = { identityStore.getApprovedClientPins() },
                        bindAddress = bindAddr?.hostAddress,
                        port = tlsPort,
                        onAuthorizedSocket = { sock -> applyNativeTcpKeepAlive(sock) },
                        workerFactory = { sslSocket, _ ->
                            val worker = UsbIpServerWorker(
                                socket = sslSocket,
                                hostManager = UsbHostManager.get(applicationContext),
                                onPacketTransferred = { packets, bytes ->
                                    totalPackets.addAndGet(packets)
                                    totalBytes.addAndGet(bytes)
                                },
                                onClientDisconnected = { deadWorker ->
                                    activeWorkers.remove(deadWorker)
                                    updateClientCount()
                                },
                                sessionRegistry = sessionRegistry
                            )
                            activeWorkers.add(worker)
                            updateClientCount()
                            worker
                        }
                    )
                    if (!isActive || stopping) {
                        try { server.close() } catch (_: Exception) {}
                        return@launch
                    }
                    secureTlsServer = server
                    server.start()
                    _serverStats.value = ServerRuntimeStats(
                        isRunning = true,
                        listeningIp = localIp,
                        listeningPort = server.localPort,
                        activeClientsCount = 0
                    )
                    Log.i(TAG, "USBAnywhere Secure mTLS Server started on $localIp:${server.localPort} (pin=${PinFormatter.shortPreview(identity.pinSha256)}...)")
                    startStatsMonitor(localIp)
                    requestMissingUsbPermissions()
                } catch (e: Exception) {
                    Log.e(TAG, "Secure mTLS server error: ${e.message}")
                    secureTlsServer = null
                    _serverStats.value = _serverStats.value.copy(
                        isRunning = false,
                        lastError = e.message
                    )
                }
            }
            return
        }

        acceptJob = serviceScope.launch {
            try {
                val port = com.usbanywhere.data.AppPreferences.getServerPort(applicationContext)
                val bindAddr = resolveBindInetAddress()
                val socket = openBoundServerSocket(port, bindAddr)
                serverSocket = socket
                val localIp = bindAddr?.hostAddress ?: getLocalIpAddress()

                _serverStats.value = ServerRuntimeStats(
                    isRunning = true,
                    listeningIp = localIp,
                    listeningPort = port,
                    activeClientsCount = 0
                )
                Log.i(TAG, "USBAnywhere USB/IP Server started on $localIp:$port")

                // Start mDNS, UDP discovery, and TCP 3241 control responders in parallel
                registerNsdService(port)
                startUdpResponder()
                startTcpControlResponder()
                startStatsMonitor(localIp)
                requestMissingUsbPermissions()

                while (isActive && !socket.isClosed) {
                    val clientSocket: Socket = socket.accept()
                    try {
                        clientSocket.tcpNoDelay = true
                        clientSocket.keepAlive = true
                        applyNativeTcpKeepAlive(clientSocket)
                    } catch (_: Exception) {}
                    Log.i(TAG, "Accepted connection from ${clientSocket.inetAddress}")

                    val worker = UsbIpServerWorker(
                        socket = clientSocket,
                        hostManager = UsbHostManager.get(applicationContext),
                        onPacketTransferred = { packets, bytes ->
                            totalPackets.addAndGet(packets)
                            totalBytes.addAndGet(bytes)
                        },
                        onClientDisconnected = { deadWorker ->
                            activeWorkers.remove(deadWorker)
                            updateClientCount()
                        },
                        sessionRegistry = sessionRegistry
                    )
                    activeWorkers.add(worker)
                    updateClientCount()
                    Thread(worker, "UsbIpWorker-${clientSocket.inetAddress}").start()
                }
            } catch (e: Exception) {
                if (isActive) {
                    Log.e(TAG, "Server socket error: ${e.message}")
                    _serverStats.value = _serverStats.value.copy(
                        isRunning = false,
                        lastError = e.message
                    )
                }
            }
        }
    }

    /** Devices plugged in before the server started never send an attach event. */
    private fun requestMissingUsbPermissions() {
        try {
            UsbHostManager.get(applicationContext).requestMissingPermissions()
        } catch (e: Exception) {
            Log.w(TAG, "Could not check USB permissions on start: ${e.message}")
        }
    }

    private fun registerNsdService(port: Int) {
        try {
            nsdManager = getSystemService(Context.NSD_SERVICE) as? NsdManager
            val rawName = "USBAnywhere-${Build.MODEL.replace(" ", "-")}"
            val serviceInfo = NsdServiceInfo().apply {
                serviceName = rawName
                serviceType = NSD_SERVICE_TYPE
                setPort(port)
                setAttribute("proto", "usbip")
                setAttribute("platform", "android")
                if (hasAudioClassDevice(hostManager?.connectedDevices?.value ?: emptyList())) {
                    setAttribute("audio", "1")
                }
            }

            registrationListener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(registeredInfo: NsdServiceInfo) {
                    Log.i(TAG, "mDNS Service registered: ${registeredInfo.serviceName}")
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "mDNS Service registration failed: $errorCode")
                }

                override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                    Log.i(TAG, "mDNS Service unregistered successfully")
                }

                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.w(TAG, "mDNS Service unregistration failed: $errorCode")
                }
            }

            nsdManager?.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener)
        } catch (e: Exception) {
            Log.w(TAG, "Exception during mDNS registration: ${e.message}")
        }
    }

    private fun unregisterNsdService() {
        try {
            registrationListener?.let { nsdManager?.unregisterService(it) }
        } catch (e: Exception) {
            Log.w(TAG, "Exception during mDNS unregistration: ${e.message}")
        }
        registrationListener = null
    }

    private fun startUdpResponder() {
        udpResponderJob?.cancel()
        udpResponderJob = serviceScope.launch {
            try {
                val socket = DatagramSocket(DISCOVERY_PORT)
                udpResponderSocket = socket
                val buffer = ByteArray(1024)
                val packet = DatagramPacket(buffer, buffer.size)
                val serverName = "USBANYWHERE_SERVER:${Build.MODEL}"
                val responseBytes = serverName.toByteArray()

                while (isActive && !socket.isClosed) {
                    try {
                        socket.receive(packet)
                        val receivedStr = String(packet.data, 0, packet.length).trim()
                        if (receivedStr == PROBE_MESSAGE) {
                            val replyPacket = DatagramPacket(
                                responseBytes,
                                responseBytes.size,
                                packet.address,
                                packet.port
                            )
                            socket.send(replyPacket)
                            Log.d(TAG, "Replied to UDP discovery probe from ${packet.address}")
                        }
                    } catch (e: Exception) {
                        if (!isActive || socket.isClosed) break
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "UDP Responder socket could not bind: ${e.message}")
            }
        }
    }

    private fun stopUdpResponder() {
        udpResponderJob?.cancel()
        try {
            udpResponderSocket?.close()
        } catch (_: Exception) {}
        udpResponderSocket = null
        tcpControlJob?.cancel()
        try {
            tcpControlSocket?.close()
        } catch (_: Exception) {}
        tcpControlSocket = null
    }

    /** Mutating control commands are limited to loopback, link-local, RFC1918 and CGNAT (Tailscale/ZeroTier) peers. */
    private fun isTrustedControlPeer(addr: java.net.InetAddress?): Boolean {
        if (addr == null) return false
        if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress) return true
        val b = addr.address
        return b.size == 4 && (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 0x40
    }

    private fun startTcpControlResponder() {
        tcpControlJob?.cancel()
        tcpControlJob = serviceScope.launch {
            try {
                val ctrlSocket = openBoundServerSocket(DISCOVERY_PORT, resolveBindInetAddress())
                tcpControlSocket = ctrlSocket
                while (isActive && !ctrlSocket.isClosed) {
                    val client = try { ctrlSocket.accept() } catch (_: Exception) { break }
                    launch {
                        try {
                            client.soTimeout = 2500
                            val line = client.getInputStream().bufferedReader(Charsets.UTF_8).readLine()?.trim() ?: ""
                            val parts = line.split(" ", limit = 2)
                            val cmd = parts.firstOrNull()?.uppercase() ?: ""
                            val arg = parts.getOrNull(1)?.trim() ?: ""
                            val hm = UsbHostManager.get(applicationContext)
                            val mutating = cmd == "BIND" || cmd == "UNBIND" || cmd == "PAIR"
                            val response = if (mutating && !isTrustedControlPeer(client.inetAddress)) {
                                Log.w(TAG, "Rejected $cmd from untrusted peer ${client.inetAddress}")
                                org.json.JSONObject().put("status", "ERROR").put("message", "Forbidden").toString()
                            } else when (cmd) {
                                "PAIR" -> {
                                    val vr = com.usbanywhere.security.PairingCodeManager.verifyCode(arg)
                                    if (!vr.success) {
                                        org.json.JSONObject().put("status", "DENIED").put("message", vr.message).toString()
                                    } else {
                                        val hostName = android.os.Build.MODEL ?: "Android"
                                        org.json.JSONObject()
                                            .put("status", "OK")
                                            .put("server", hostName)
                                            .put("server_name", hostName)
                                            .put("token", vr.controlToken)
                                            .put("control_token", vr.controlToken)
                                            .put("tls_port", com.usbanywhere.security.TlsSocketFactoryHelper.TLS_PORT)
                                            .put("tls_fingerprint", "")
                                            .toString()
                                    }
                                }
                                "LIST" -> {
                                    val arr = org.json.JSONArray()
                                    val devices = hm.connectedDevices.value
                                    for (d in devices) {
                                        val obj = org.json.JSONObject()
                                        obj.put("busid", d.busId)
                                        obj.put("vid", d.vendorHex.lowercase())
                                        obj.put("pid", d.productHex.lowercase())
                                        obj.put("description", d.friendlyName)
                                        obj.put("shared", hm.isExportAllowed(d.busId))
                                        obj.put("attached", d.isAttached)
                                        // Optional descriptor strings; older clients ignore extra keys.
                                        DescriptorNameExport.manufacturer(d).takeIf { it.isNotEmpty() }?.let { obj.put("manufacturer", it) }
                                        DescriptorNameExport.product(d).takeIf { it.isNotEmpty() }?.let { obj.put("product", it) }
                                        arr.put(obj)
                                    }
                                    val reply = org.json.JSONObject().put("devices", arr)
                                    val names = DescriptorNameExport.collect(devices)
                                    if (names.isNotEmpty()) {
                                        val map = org.json.JSONObject()
                                        for ((busId, pair) in names) {
                                            val entry = org.json.JSONObject()
                                            if (pair.first.isNotEmpty()) entry.put("manufacturer", pair.first)
                                            if (pair.second.isNotEmpty()) entry.put("product", pair.second)
                                            map.put(busId, entry)
                                        }
                                        reply.put("descriptor_names", map)
                                    }
                                    reply.toString()
                                }
                                "BIND", "UNBIND" -> {
                                    if (!isValidBusId(arg)) {
                                        org.json.JSONObject().put("status", "ERROR").put("busid", arg).put("message", "Invalid BusId").toString()
                                    } else if (cmd == "BIND" && !hm.isAllowedByHandoffPolicy(arg)) {
                                        org.json.JSONObject().put("status", "DENIED").put("busid", arg)
                                            .put("message", "Blocked by device handoff policy").toString()
                                    } else {
                                        val ok = hm.setTemporaryShare(arg, cmd == "BIND")
                                        org.json.JSONObject().put("status", if (ok) "OK" else "DENIED")
                                            .put("busid", arg).toString()
                                    }
                                }
                                "STATUS" -> {
                                    val versionName = try {
                                        @Suppress("DEPRECATION")
                                        packageManager.getPackageInfo(packageName, 0).versionName ?: BuildConfig.VERSION_NAME
                                    } catch (_: Exception) {
                                        BuildConfig.VERSION_NAME
                                    }
                                    org.json.JSONObject()
                                        .put("status", "OK")
                                        .put("version", versionName)
                                        .put("platform", "android")
                                        .toString()
                                }
                                else -> org.json.JSONObject().put("status", "ERROR").put("message", "Unknown command").toString()
                            }
                            val out = client.getOutputStream()
                            out.write((response + "\n").toByteArray(Charsets.UTF_8))
                            out.flush()
                        } catch (_: Exception) {
                        } finally {
                            try { client.close() } catch (_: Exception) {}
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "TCP 3241 control socket could not bind: ${e.message}")
            }
        }
    }

    private fun startStatsMonitor(ip: String) {
        statsJob?.cancel()
        statsJob = serviceScope.launch {
            while (isActive) {
                delay(1000)
                val now = System.currentTimeMillis()
                val currentPackets = totalPackets.get()
                val deltaPackets = currentPackets - lastPacketCount
                val deltaSec = (now - lastStatsTimestamp) / 1000.0
                val hz = if (deltaSec > 0) deltaPackets / deltaSec else 0.0

                lastPacketCount = currentPackets
                lastStatsTimestamp = now

                _serverStats.value = _serverStats.value.copy(
                    isRunning = true,
                    listeningIp = ip,
                    activeClientsCount = activeWorkers.size,
                    totalPacketsSent = currentPackets,
                    totalBytesSent = totalBytes.get(),
                    currentPollingRateHz = hz
                )
                refreshWakeLock()
                refreshNotificationIfNeeded(_serverStats.value.listeningPort, activeWorkers.size)
            }
        }
    }

    private fun disconnectClients() {
        for (w in activeWorkers) {
            try { w.close() } catch (_: Exception) {}
        }
        activeWorkers.clear()
        sessionRegistry.clearAll()
        updateClientCount()
    }

    private fun updateClientCount() {
        _serverStats.value = _serverStats.value.copy(
            activeClientsCount = activeWorkers.size
        )
    }

    private fun removeForegroundNotification() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    private suspend fun stopServerSuspended(releaseWakeAndNotif: Boolean = true) {
        unregisterNsdService()
        val oldUdpJob = udpResponderJob
        udpResponderJob = null
        val oldTcpJob = tcpControlJob
        tcpControlJob = null
        stopUdpResponder()
        try { tcpControlSocket?.close() } catch (_: Exception) {}
        tcpControlSocket = null
        try { secureTlsServer?.close() } catch (_: Exception) {}
        secureTlsServer = null
        val oldAcceptJob = acceptJob
        acceptJob = null
        val oldStatsJob = statsJob
        statsJob = null
        for (w in activeWorkers) {
            try { w.close() } catch (_: Exception) {}
        }
        activeWorkers.clear()
        sessionRegistry.clearAll()
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        try { oldUdpJob?.cancelAndJoin() } catch (_: Exception) {}
        try { oldTcpJob?.cancelAndJoin() } catch (_: Exception) {}
        try { oldAcceptJob?.cancelAndJoin() } catch (_: Exception) {}
        try { oldStatsJob?.cancelAndJoin() } catch (_: Exception) {}
        if (releaseWakeAndNotif) {
            releaseLocks()
            removeForegroundNotification()
        }
        _serverStats.value = ServerRuntimeStats(
            isRunning = false,
            listeningIp = "0.0.0.0",
            activeClientsCount = 0
        )
        Log.i(TAG, "USBAnywhere USB/IP Server stopped")
    }

    private fun stopServer() {
        unregisterNsdService()
        stopUdpResponder()
        tcpControlJob?.cancel()
        tcpControlJob = null
        try {
            tcpControlSocket?.close()
        } catch (_: Exception) {}
        tcpControlSocket = null
        try {
            secureTlsServer?.close()
        } catch (_: Exception) {}
        secureTlsServer = null
        acceptJob?.cancel()
        statsJob?.cancel()
        for (w in activeWorkers) {
            w.close()
        }
        activeWorkers.clear()
        sessionRegistry.clearAll()
        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        serverSocket = null
        releaseLocks()
        removeForegroundNotification()

        _serverStats.value = ServerRuntimeStats(
            isRunning = false,
            listeningIp = "0.0.0.0",
            activeClientsCount = 0
        )
        Log.i(TAG, "USBAnywhere USB/IP Server stopped")
    }

    private fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            for (intf in interfaces) {
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: "0.0.0.0"
                    }
                }
            }
        } catch (_: Exception) {}
        return "0.0.0.0"
    }
}
