package com.usbanywhere.security

import com.usbanywhere.protocol.UsbIpConstants
import com.usbanywhere.protocol.UsbIpPackets
import com.usbanywhere.server.UsbHostManager
import com.usbanywhere.server.UsbIpServerWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

class SecureMutualTlsTest {

    private fun generateEcP256(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        }.generateKeyPair()

    private fun issueLeaf(kp: KeyPair, cn: String, ekuOid: String, offsetFromMs: Long = -60_000L, durationMs: Long = 3_600_000L): X509Certificate {
        val now = System.currentTimeMillis()
        return MinimalX509DerEncoder.issueSelfSignedLeaf(
            privateKey = kp.private,
            publicKey = kp.public,
            commonName = cn,
            ekuOid = ekuOid,
            notBefore = Date(now + offsetFromMs),
            notAfter = Date(now + offsetFromMs + durationMs)
        )
    }

    @Test
    fun pinFormatterNormalizesAndFormats() {
        val hex = "0a1b2c3d".repeat(8)
        val spaced = hex.uppercase().chunked(4).joinToString(" : ")
        assertEquals(hex, PinFormatter.normalizePin(spaced))
        assertNull(PinFormatter.normalizePin("deadbeef"))
        assertNull(PinFormatter.normalizePin("z".repeat(64)))
        assertEquals(hex.chunked(4).joinToString(" "), PinFormatter.formatPin(hex))
    }

    @Test
    fun leafVerifierAcceptsValidAndRejectsBadPinEkuAndExpiry() {
        val serverKp = generateEcP256()
        val serverCert = issueLeaf(serverKp, "USBAnywhere Test Server", LeafCertificateVerifier.SERVER_AUTH_OID)
        val serverPin = LeafCertificateVerifier.computeSha256Pin(serverCert)

        assertEquals(serverPin, LeafCertificateVerifier.verify(serverCert, setOf(serverPin), LeafCertificateVerifier.SERVER_AUTH_OID))
        // Wrong EKU
        assertNull(LeafCertificateVerifier.verify(serverCert, setOf(serverPin), LeafCertificateVerifier.CLIENT_AUTH_OID))
        // Wrong pin
        assertNull(LeafCertificateVerifier.verify(serverCert, setOf("f".repeat(64)), LeafCertificateVerifier.SERVER_AUTH_OID))
        // Expired
        assertNull(LeafCertificateVerifier.verify(serverCert, setOf(serverPin), LeafCertificateVerifier.SERVER_AUTH_OID, nowMs = System.currentTimeMillis() + 10_000_000L))
    }

    @Test
    fun loopbackMutualTlsAllowsApprovedPinAndRejectsUnapproved() {
        val serverKp = generateEcP256()
        val serverCert = issueLeaf(serverKp, "USBAnywhere Android Test", LeafCertificateVerifier.SERVER_AUTH_OID)
        val serverPin = LeafCertificateVerifier.computeSha256Pin(serverCert)
        val serverIdentity = ServerIdentity(serverKp.private, serverCert, serverPin)

        val goodClientKp = generateEcP256()
        val goodClientCert = issueLeaf(goodClientKp, "USBAnywhere PC Good", LeafCertificateVerifier.CLIENT_AUTH_OID)
        val goodClientPin = LeafCertificateVerifier.computeSha256Pin(goodClientCert)

        val badClientKp = generateEcP256()
        val badClientCert = issueLeaf(badClientKp, "USBAnywhere PC Bad", LeafCertificateVerifier.CLIENT_AUTH_OID)

        val approved = java.util.concurrent.CopyOnWriteArraySet<String>().apply { add(goodClientPin) }
        val connectedLatch = CountDownLatch(1)
        val server = SecureTlsUsbServer(
            identity = serverIdentity,
            approvedPinsProvider = { approved.toSet() },
            bindAddress = "127.0.0.1",
            port = 0,
            workerFactory = { sslSocket, _ ->
                // Minimal inline UsbIpServerWorker replacement via socket echo/devlist check inside worker run is not mockable without Android Context;
                // use a lightweight direct worker wrapper? No, UsbIpServerWorker requires UsbHostManager; verify via a dummy UsbIpServerWorker is skipped here.
                error("unreachable in direct handshake test")
            }
        )

        // Verify TLS client context helper builds properly and validates server pin.
        val goodCtx = buildClientSslContext(goodClientKp.private, goodClientCert, serverPin)
        val badCtx = buildClientSslContext(badClientKp.private, badClientCert, serverPin)
        assertNotNull(goodCtx)
        assertNotNull(badCtx)

        server.use { srv ->
            srv.start()
            val port = srv.localPort
            assertTrue(port > 0)

            // Unapproved client must fail TLS handshake (or receive immediate TLS 1.3 rejection alert/EOF on first read).
            var badFailed = false
            try {
                (badCtx.socketFactory.createSocket("127.0.0.1", port) as SSLSocket).use { s ->
                    s.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                    s.soTimeout = 3000
                    s.startHandshake()
                    val first = s.inputStream.read()
                    if (first == -1) badFailed = true
                }
            } catch (_: Exception) {
                badFailed = true
            }
            assertTrue("Unapproved client cert must be rejected", badFailed)

            // Approved client must complete mutual TLS handshake cleanly.
            (goodCtx.socketFactory.createSocket("127.0.0.1", port) as SSLSocket).use { s ->
                s.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                s.soTimeout = 3000
                s.startHandshake()
                assertTrue(s.session.protocol == "TLSv1.3" || s.session.protocol == "TLSv1.2")
            }
        }
        // Keep compiler happy about unused imports/latch if unused.
        assertEquals(1L, connectedLatch.count)
    }

    @Test
    fun loopbackMutualTlsDisconnectPinRevokesActivePeerImmediately() {
        val serverKp = generateEcP256()
        val serverCert = issueLeaf(serverKp, "USBAnywhere Android Test", LeafCertificateVerifier.SERVER_AUTH_OID)
        val serverPin = LeafCertificateVerifier.computeSha256Pin(serverCert)
        val serverIdentity = ServerIdentity(serverKp.private, serverCert, serverPin)

        val clientKp = generateEcP256()
        val clientCert = issueLeaf(clientKp, "USBAnywhere PC Revoke", LeafCertificateVerifier.CLIENT_AUTH_OID)
        val clientPin = LeafCertificateVerifier.computeSha256Pin(clientCert)

        val peerStarted = CountDownLatch(1)
        val workerClosed = CountDownLatch(1)

        val server = SecureTlsUsbServer(
            identity = serverIdentity,
            approvedPinsProvider = { setOf(clientPin) },
            bindAddress = "127.0.0.1",
            port = 0,
            workerFactory = { sslSocket, _ ->
                object : PeerWorker {
                    override fun run() {
                        peerStarted.countDown()
                        try {
                            val buf = ByteArray(16)
                            while (sslSocket.inputStream.read(buf) != -1) {
                                // Hold connection open until revoked.
                            }
                        } catch (_: Exception) {
                            // Expected on socket teardown.
                        }
                    }

                    override fun close() {
                        workerClosed.countDown()
                        try { sslSocket.close() } catch (_: Exception) {}
                    }
                }
            }
        )

        val clientCtx = buildClientSslContext(clientKp.private, clientCert, serverPin)
        server.use { srv ->
            srv.start()
            (clientCtx.socketFactory.createSocket("127.0.0.1", srv.localPort) as SSLSocket).use { s ->
                s.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                s.soTimeout = 3000
                s.startHandshake()

                assertTrue("Expected PeerWorker to start", peerStarted.await(3, TimeUnit.SECONDS))
                assertEquals(1, srv.activeClientCount())

                val dropped = srv.disconnectPin(clientPin)
                assertEquals(1, dropped)
                assertTrue("Expected worker.close() on revoke", workerClosed.await(3, TimeUnit.SECONDS))
                assertEquals(0, srv.activeClientCount())

                var clientSawClose = false
                try {
                    val readVal = s.inputStream.read()
                    if (readVal == -1) clientSawClose = true
                } catch (_: Exception) {
                    clientSawClose = true
                }
                assertTrue("Client socket must observe immediate close after pin revoke", clientSawClose)
            }
        }
    }

    @Test
    fun loopbackMutualTlsInvokesOnAuthorizedSocketOnlyForApprovedClient() {
        val serverKp = generateEcP256()
        val serverCert = issueLeaf(serverKp, "USBAnywhere Android Test", LeafCertificateVerifier.SERVER_AUTH_OID)
        val serverPin = LeafCertificateVerifier.computeSha256Pin(serverCert)
        val serverIdentity = ServerIdentity(serverKp.private, serverCert, serverPin)

        val goodClientKp = generateEcP256()
        val goodClientCert = issueLeaf(goodClientKp, "USBAnywhere PC Good", LeafCertificateVerifier.CLIENT_AUTH_OID)
        val goodClientPin = LeafCertificateVerifier.computeSha256Pin(goodClientCert)

        val badClientKp = generateEcP256()
        val badClientCert = issueLeaf(badClientKp, "USBAnywhere PC Bad", LeafCertificateVerifier.CLIENT_AUTH_OID)

        val authorizedCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val authorizedLatch = CountDownLatch(1)
        val server = SecureTlsUsbServer(
            identity = serverIdentity,
            approvedPinsProvider = { setOf(goodClientPin) },
            bindAddress = "127.0.0.1",
            port = 0,
            onAuthorizedSocket = {
                authorizedCalls.incrementAndGet()
                authorizedLatch.countDown()
            },
            workerFactory = { sslSocket, _ ->
                object : PeerWorker {
                    override fun run() {
                        try {
                            sslSocket.inputStream.read()
                        } catch (_: Exception) {
                        }
                    }

                    override fun close() {
                        try { sslSocket.close() } catch (_: Exception) {}
                    }
                }
            }
        )

        val goodCtx = buildClientSslContext(goodClientKp.private, goodClientCert, serverPin)
        val badCtx = buildClientSslContext(badClientKp.private, badClientCert, serverPin)

        server.use { srv ->
            srv.start()

            try {
                (badCtx.socketFactory.createSocket("127.0.0.1", srv.localPort) as SSLSocket).use { s ->
                    s.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                    s.soTimeout = 3000
                    s.startHandshake()
                    s.inputStream.read()
                }
            } catch (_: Exception) {
            }
            assertEquals("Unapproved client must not trigger onAuthorizedSocket", 0, authorizedCalls.get())

            (goodCtx.socketFactory.createSocket("127.0.0.1", srv.localPort) as SSLSocket).use { s ->
                s.enabledProtocols = arrayOf("TLSv1.3", "TLSv1.2")
                s.soTimeout = 3000
                s.startHandshake()
                assertTrue("Approved client must trigger onAuthorizedSocket", authorizedLatch.await(3, TimeUnit.SECONDS))
            }
            assertEquals(1, authorizedCalls.get())
        }
    }

    private fun buildClientSslContext(priv: PrivateKey, cert: X509Certificate, expectedServerPin: String): SSLContext {
        val km = object : X509ExtendedKeyManager() {
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String> = arrayOf("c")
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String = "c"
            override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?): String = "c"
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
            override fun getCertificateChain(alias: String?): Array<X509Certificate>? = if (alias == "c") arrayOf(cert) else null
            override fun getPrivateKey(alias: String?): PrivateKey? = if (alias == "c") priv else null
        }
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                if (LeafCertificateVerifier.verify(leaf, setOf(expectedServerPin), LeafCertificateVerifier.SERVER_AUTH_OID) == null) {
                    throw SSLHandshakeException("Server pin mismatch")
                }
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return SSLContext.getInstance("TLS").apply {
            init(arrayOf(km), arrayOf(tm), SecureRandom())
        }
    }
}
