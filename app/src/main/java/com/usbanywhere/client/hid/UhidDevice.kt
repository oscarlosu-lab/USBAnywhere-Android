package com.usbanywhere.client.hid

import android.content.Context
import android.system.Os
import android.system.OsConstants
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** One input device visible to the whole Android system, created through [UhidHelper]. */
class UhidDevice private constructor(private val socket: Socket) : Closeable {
    private val input = DataInputStream(socket.getInputStream().buffered())
    private val output = DataOutputStream(socket.getOutputStream())

    /** The port may have been taken by another app after the helper ended, so it has to sign a random value. */
    private fun checkHelper(publicKey: ByteArray) {
        val nonce = ByteArray(UhidProtocol.NONCE_SIZE).also { SecureRandom().nextBytes(it) }
        output.write(nonce)
        output.flush()
        val size = input.readInt()
        if (size !in 1..128) throw IOException("Invalid helper proof")
        val proof = ByteArray(size).also { input.readFully(it) }
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKey))
        val valid = Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(nonce); verify(proof) }
        if (!valid) throw IOException("Untrusted helper")
        if (input.readInt() != UhidProtocol.VERSION) throw IOException("Helper version mismatch")
    }

    @Synchronized
    fun send(event: ByteArray) {
        output.write(ByteArray(4) { (event.size shr (24 - 8 * it)).toByte() } + event)
        output.flush()
    }

    /** Blocks until the system asks something of the device; fails when it is closed. */
    fun nextRequest(): UhidProtocol.Request? {
        val size = input.readInt()
        if (size !in 4..UhidProtocol.EVENT_MAX) throw IOException("Invalid helper message")
        return UhidProtocol.parseRequest(ByteArray(size).also { input.readFully(it) })
    }

    override fun close() {
        try { socket.close() } catch (_: Exception) {}
    }

    companion object {
        /** Returns null when the helper is not running. */
        fun open(appUid: Int): UhidDevice? {
            val socket = Socket()
            return try {
                val info = File(UhidProtocol.infoFile(appUid))
                // Only trust the shell or root with what the user types; no app can create files there.
                val stat = Os.lstat(info.path)
                if (!OsConstants.S_ISREG(stat.st_mode) || (stat.st_uid != 0 && stat.st_uid != 2000)) throw IOException("Untrusted helper")
                val (port, key) = info.readLines()
                socket.connect(InetSocketAddress("127.0.0.1", port.toInt()), HANDSHAKE_MS)
                socket.tcpNoDelay = true
                socket.soTimeout = HANDSHAKE_MS
                val device = UhidDevice(socket)
                device.checkHelper(Base64.getDecoder().decode(key))
                socket.soTimeout = 0
                device
            } catch (_: Exception) {
                try { socket.close() } catch (_: Exception) {}
                null
            }
        }

        /**
         * Command to run from a computer. It starts the code straight from the installed app, which nothing else
         * can modify, instead of a script in shared storage. Inside double quotes it is the same for every shell.
         */
        fun startCommand(context: Context) = "adb shell \"${shellCommand(context)}\""

        /** Tries to start the helper on rooted devices. */
        fun startWithRoot(context: Context): Boolean = try {
            val p = ProcessBuilder("su", "-c", shellCommand(context)).redirectErrorStream(true).start()
            p.outputStream.close()
            p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
        } catch (_: Exception) {
            false
        }

        private fun shellCommand(context: Context) =
            "CLASSPATH=${context.applicationInfo.sourceDir} nohup app_process /system/bin " +
                "${UhidHelper::class.java.name} ${context.applicationInfo.uid} >/dev/null 2>&1 </dev/null & sleep 1"

        private const val HANDSHAKE_MS = 3000
    }
}
