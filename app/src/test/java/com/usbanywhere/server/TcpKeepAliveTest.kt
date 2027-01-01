package com.usbanywhere.server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket

class TcpKeepAliveTest {

    @Test
    fun keepAliveConfigAcceptsOnlyPositiveValues() {
        assertTrue(NativeUsbfsBridge.isValidKeepAliveConfig(60, 10, 4))
        assertTrue(NativeUsbfsBridge.isValidKeepAliveConfig(1, 1, 1))

        assertFalse(NativeUsbfsBridge.isValidKeepAliveConfig(0, 10, 4))
        assertFalse(NativeUsbfsBridge.isValidKeepAliveConfig(60, 0, 4))
        assertFalse(NativeUsbfsBridge.isValidKeepAliveConfig(60, 10, 0))
        assertFalse(NativeUsbfsBridge.isValidKeepAliveConfig(-1, 10, 4))
        assertFalse(NativeUsbfsBridge.isValidKeepAliveConfig(60, -5, 4))
        assertFalse(NativeUsbfsBridge.isValidKeepAliveConfig(60, 10, -2))
    }

    @Test
    fun configureTcpKeepAliveReturnsFalseSafelyOnOldApiInvalidArgsOrJvm() {
        Socket().use { socket ->
            assertFalse(NativeUsbfsBridge.configureTcpKeepAlive(socket, sdkInt = 26))
            assertFalse(NativeUsbfsBridge.configureTcpKeepAlive(socket, sdkInt = 28))
            assertFalse(NativeUsbfsBridge.configureTcpKeepAlive(socket, idleSec = 0, sdkInt = 34))
            assertFalse(NativeUsbfsBridge.configureTcpKeepAlive(socket, intervalSec = -1, sdkInt = 34))
            assertFalse(NativeUsbfsBridge.configureTcpKeepAlive(socket, probeCount = 0, sdkInt = 34))
            // Under JVM unit tests the native library is absent; wrapper must fall back without throwing.
            assertFalse(NativeUsbfsBridge.configureTcpKeepAlive(socket, sdkInt = 34))
        }
    }
}
