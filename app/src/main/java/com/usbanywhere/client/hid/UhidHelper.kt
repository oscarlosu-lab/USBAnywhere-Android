package com.usbanywhere.client.hid

import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.util.Base64
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Small program started outside the app with the rights of the Android shell (or root). Normal apps may not
 * create input devices, so it opens /dev/uhid on behalf of the app whose user ID it was started for.
 * Each connection is one virtual device, which disappears when the connection ends.
 *
 * Android forbids local sockets between apps and the shell, so it listens on the loopback address. It looks up
 * who owns each connection, and proves its own identity with a key published where only the shell can write.
 */
object UhidHelper {
    @JvmStatic
    fun main(args: Array<String>) {
        val uid = args.firstOrNull()?.toIntOrNull()
        if (uid == null || uid < 10000) {
            System.err.println("Usage: UhidHelper <app uid>")
            exitProcess(2)
        }
        stopPrevious(uid)
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val key = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        publish(uid, "${server.localPort}\n${Base64.getEncoder().encodeToString(key.public.encoded)}\n")
        println("USBAnywhere input helper ready")
        while (true) {
            val client = server.accept()
            thread(isDaemon = true) {
                if (owner(client) == uid) serve(client, key.private) else client.close()
            }
        }
    }

    private fun stopPrevious(uid: Int) {
        File("/proc").listFiles { f -> f.name.all(Char::isDigit) }?.forEach { dir ->
            val pid = dir.name.toInt()
            val args = try { File(dir, "cmdline").readText().split('\u0000') } catch (_: IOException) { return@forEach }
            if (pid == Process.myPid() || !args[0].substringAfterLast('/').startsWith("app_process")) return@forEach
            if (UhidHelper::class.java.name !in args || "$uid" !in args) return@forEach
            try { Os.kill(pid, OsConstants.SIGTERM) } catch (_: ErrnoException) {}
        }
    }

    private fun publish(uid: Int, text: String) {
        val target = File(UhidProtocol.infoFile(uid))
        val temp = File(target.path + ".tmp")
        temp.writeText(text)
        Os.chmod(temp.path, 420) // rw-r--r--
        Os.rename(temp.path, target.path)
    }

    private fun owner(client: Socket): Int? = try {
        listOf("/proc/net/tcp", "/proc/net/tcp6").firstNotNullOfOrNull { table ->
            File(table).useLines { UhidProtocol.ownerUid(it, client.port, client.localPort) }
        }
    } catch (_: IOException) {
        null
    }

    private fun serve(client: Socket, key: PrivateKey) {
        var fd: FileDescriptor? = null
        try {
            client.tcpNoDelay = true
            val input = DataInputStream(client.getInputStream().buffered())
            val output = DataOutputStream(client.getOutputStream().buffered())
            client.soTimeout = 3000
            val nonce = ByteArray(UhidProtocol.NONCE_SIZE).also { input.readFully(it) }
            client.soTimeout = 0
            val proof = Signature.getInstance("SHA256withECDSA").run { initSign(key); update(nonce); sign() }
            output.writeInt(proof.size)
            output.write(proof)
            fd = Os.open("/dev/uhid", OsConstants.O_RDWR, 0)
            val device = fd
            output.writeInt(UhidProtocol.VERSION)
            output.flush()
            thread(isDaemon = true) {
                try {
                    val buf = ByteArray(UhidProtocol.EVENT_MAX)
                    while (true) {
                        val n = Os.read(device, buf, 0, buf.size)
                        if (n <= 0) break
                        output.writeInt(n)
                        output.write(buf, 0, n)
                        output.flush()
                    }
                } catch (_: Exception) {
                }
            }
            while (true) {
                val size = input.readInt()
                if (size !in 4..UhidProtocol.EVENT_MAX) break
                val event = ByteArray(size).also { input.readFully(it) }
                val type = ByteBuffer.wrap(event).order(ByteOrder.LITTLE_ENDIAN).int
                if (type !in UhidProtocol.FROM_APP) break
                Os.write(device, event, 0, size)
            }
        } catch (_: Exception) {
        } finally {
            // Destroying first also wakes up the reader, which would otherwise keep the device alive.
            fd?.let {
                try { Os.write(it, byteArrayOf(UhidProtocol.DESTROY.toByte(), 0, 0, 0), 0, 4) } catch (_: Exception) {}
                try { Os.close(it) } catch (_: Exception) {}
            }
            try { client.close() } catch (_: Exception) {}
        }
    }
}
