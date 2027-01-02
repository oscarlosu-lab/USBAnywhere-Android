package com.usbanywhere.client.urb

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/** Offers a remote device to other apps as a TCP port of this same phone (127.0.0.1), one app at a time. */
class LocalPortBridge(preferredPort: Int) : Closeable {
    private val server = listen(preferredPort)
    @Volatile private var client: Socket? = null
    val port: Int get() = server.localPort

    suspend fun run(
        onOpen: suspend () -> Unit,
        onClose: suspend () -> Unit,
        toDevice: suspend (ByteArray) -> Unit,
        fromDevice: (suspend (suspend (ByteArray) -> Unit) -> Unit)?
    ): Unit = withContext(Dispatchers.IO) {
        while (true) {
            val app = server.accept()
            client = app
            app.tcpNoDelay = true
            try {
                onOpen()
                coroutineScope {
                    val reader = fromDevice?.let { source ->
                        launch {
                            try {
                                source { data -> app.getOutputStream().write(data) }
                            } finally {
                                try { app.close() } catch (_: IOException) {}
                            }
                        }
                    }
                    val buf = ByteArray(4096)
                    try {
                        while (true) {
                            val n = try { app.getInputStream().read(buf) } catch (_: IOException) { -1 }
                            if (n < 0) break
                            toDevice(buf.copyOf(n))
                        }
                    } finally {
                        reader?.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // The local app went away or the device refused; wait for the next app.
            } finally {
                try { app.close() } catch (_: IOException) {}
                client = null
            }
            try { onClose() } catch (_: IOException) {}
        }
        @Suppress("UNREACHABLE_CODE") Unit
    }

    override fun close() {
        try { server.close() } catch (_: IOException) {}
        try { client?.close() } catch (_: IOException) {}
    }

    private companion object {
        fun listen(preferred: Int): ServerSocket {
            val local = InetAddress.getByName("127.0.0.1")
            for (port in listOf(preferred, preferred + 1, preferred + 2, 0)) {
                val s = ServerSocket()
                try {
                    s.reuseAddress = true
                    s.bind(InetSocketAddress(local, port), 1)
                    return s
                } catch (e: IOException) {
                    s.close()
                    if (port == 0) throw e
                }
            }
            throw IOException("No free port")
        }
    }
}
