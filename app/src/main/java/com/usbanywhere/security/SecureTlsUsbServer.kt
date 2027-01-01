package com.usbanywhere.security

import android.util.Log
import com.usbanywhere.server.UsbIpServerWorker
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

interface PeerWorker : Runnable, Closeable

/**
 * Dual-stack mutual TLS 1.3 (with TLS 1.2 fallback for older OS clients) USB/IP server listener.
 * Enforces pinned client certificates with EKU=clientAuth and supports instant per-pin revocation.
 */
class SecureTlsUsbServer(
    private val identity: ServerIdentity,
    private val approvedPinsProvider: () -> Set<String>,
    private val bindAddress: String? = null,
    private val port: Int = TlsSocketFactoryHelper.TLS_PORT,
    private val onAuthorizedSocket: (Socket) -> Unit = {},
    private val workerFactory: (SSLSocket, clientPin: String) -> PeerWorker
) : Closeable {

    companion object {
        private const val TAG = "SecureTlsUsbServer"
        private const val SERVER_ALIAS = "usbanywhere-mtls-server"
    }

    private data class ActivePeer(
        val clientPin: String,
        val socket: SSLSocket,
        val worker: PeerWorker
    )

    private val activePeers = CopyOnWriteArrayList<ActivePeer>()
    private val handshakingSockets = ConcurrentHashMap.newKeySet<SSLSocket>()
    @Volatile private var running = false
    private var serverSocket: SSLServerSocket? = null
    private var acceptThread: Thread? = null

    val localPort: Int
        get() = serverSocket?.localPort ?: port

    fun start() {
        if (running) return
        val sslContext = buildSslContext()
        val ss = sslContext.serverSocketFactory.createServerSocket() as SSLServerSocket
        ss.reuseAddress = true
        val bindTarget = if (!bindAddress.isNullOrBlank()) {
            InetSocketAddress(InetAddress.getByName(bindAddress.trim()), port)
        } else {
            InetSocketAddress(port)
        }
        ss.bind(bindTarget, 16)
        ss.needClientAuth = true
        val supported = ss.supportedProtocols.toSet()
        val preferred = listOf("TLSv1.3", "TLSv1.2").filter { supported.contains(it) }
        if (preferred.isNotEmpty()) {
            ss.enabledProtocols = preferred.toTypedArray()
        }
        serverSocket = ss
        running = true
        acceptThread = Thread({ acceptLoop(ss) }, "UsbIpSecureAccept").apply {
            isDaemon = true
            start()
        }
        safeLog("info", "Secure mTLS server listening on port ${ss.localPort} (pin=${PinFormatter.shortPreview(identity.pinSha256)}...)")
    }

    private fun acceptLoop(ss: SSLServerSocket) {
        while (running && !ss.isClosed) {
            val client = try {
                ss.accept() as SSLSocket
            } catch (_: Exception) {
                break
            }
            Thread({ handleClient(client) }, "UsbIpSecurePeer").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handleClient(sslSocket: SSLSocket) {
        handshakingSockets.add(sslSocket)
        try {
            if (!running) {
                try { sslSocket.close() } catch (_: Exception) {}
                return
            }
            sslSocket.tcpNoDelay = true
            sslSocket.keepAlive = true
            sslSocket.soTimeout = 10_000
            sslSocket.startHandshake()
            sslSocket.soTimeout = 0
            if (!running) {
                try { sslSocket.close() } catch (_: Exception) {}
                return
            }

            val peerLeaf = sslSocket.session.peerCertificates.firstOrNull() as? X509Certificate
            val verifiedPin = LeafCertificateVerifier.verify(
                cert = peerLeaf,
                allowedPins = approvedPinsProvider(),
                requiredEkuOid = LeafCertificateVerifier.CLIENT_AUTH_OID
            )
            if (verifiedPin == null) {
                safeLog("warn", "Rejected mTLS client: certificate pin not approved")
                try { sslSocket.close() } catch (_: Exception) {}
                return
            }

            try { onAuthorizedSocket(sslSocket) } catch (_: Exception) {}

            val worker = workerFactory(sslSocket, verifiedPin)
            val entry = ActivePeer(verifiedPin, sslSocket, worker)
            activePeers.add(entry)
            handshakingSockets.remove(sslSocket)
            if (!running) {
                activePeers.remove(entry)
                try { worker.close() } catch (_: Exception) {}
                try { sslSocket.close() } catch (_: Exception) {}
                return
            }
            try {
                worker.run()
            } finally {
                activePeers.remove(entry)
            }
        } catch (e: Exception) {
            safeLog("debug", "mTLS peer closed: ${e.javaClass.simpleName}: ${e.message}")
            try { sslSocket.close() } catch (_: Exception) {}
        } finally {
            handshakingSockets.remove(sslSocket)
        }
    }

    fun disconnectPin(rawPin: String): Int {
        val target = PinFormatter.normalizePin(rawPin) ?: return 0
        var count = 0
        for (peer in activePeers.toList()) {
            if (peer.clientPin == target) {
                activePeers.remove(peer)
                try { peer.worker.close() } catch (_: Exception) {}
                try { peer.socket.close() } catch (_: Exception) {}
                count++
            }
        }
        return count
    }

    fun activeClientCount(): Int = activePeers.size

    override fun close() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        for (sock in handshakingSockets.toList()) {
            handshakingSockets.remove(sock)
            try { sock.close() } catch (_: Exception) {}
        }
        for (peer in activePeers.toList()) {
            activePeers.remove(peer)
            try { peer.worker.close() } catch (_: Exception) {}
            try { peer.socket.close() } catch (_: Exception) {}
        }
        try { acceptThread?.join(500) } catch (_: InterruptedException) {}
        acceptThread = null
    }

    private fun buildSslContext(): SSLContext {
        val keyManager = object : X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? = null
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> = arrayOf(SERVER_ALIAS)
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String = SERVER_ALIAS
            override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?): String = SERVER_ALIAS
            override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
                if (alias == SERVER_ALIAS) arrayOf(identity.certificate) else null
            override fun getPrivateKey(alias: String?): PrivateKey? =
                if (alias == SERVER_ALIAS) identity.privateKey else null
        }

        val trustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Missing client certificate")
                val matched = LeafCertificateVerifier.verify(
                    cert = leaf,
                    allowedPins = approvedPinsProvider(),
                    requiredEkuOid = LeafCertificateVerifier.CLIENT_AUTH_OID
                )
                if (matched == null) {
                    throw CertificateException("Client certificate pin is not approved")
                }
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Server trust check not supported on server listener")
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        return SSLContext.getInstance("TLS").apply {
            init(arrayOf(keyManager), arrayOf(trustManager), SecureRandom())
        }
    }

    private fun safeLog(level: String, message: String) {
        try {
            when (level) {
                "info" -> Log.i(TAG, message)
                "warn" -> Log.w(TAG, message)
                else -> Log.d(TAG, message)
            }
        } catch (_: Exception) {
            // JVM unit test environment without Android Log
        }
    }
}
