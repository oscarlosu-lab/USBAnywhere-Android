package com.usbanywhere.server

import com.usbanywhere.client.bridge.VirtualInputBridge
import com.usbanywhere.gaming.dualsense.DualSenseProfile
import com.usbanywhere.gaming.dualsense.IsochronousJitterBuffer
import com.usbanywhere.protocol.UsbIpConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataPlaneHardeningTest {

    @Test
    fun `ep0 clear halt is always skipped and canceled urb never becomes epipe`() {
        assertTrue(UrbSession.isEp0ClearHalt(0x00))
        assertTrue(UrbSession.isEp0ClearHalt(0x80))
        assertFalse(UrbSession.isEp0ClearHalt(0x01))
        assertFalse(UrbSession.isEp0ClearHalt(0x81))

        assertEquals(30_000L, UrbSession.SLOW_OUT_DRAIN_TIMEOUT_MS)
        assertEquals(UsbIpConstants.ECONNRESET, UrbSession.mapTransferErrorStatus(-125, wasCanceled = true))
        assertEquals(UsbIpConstants.ECONNRESET, UrbSession.mapTransferErrorStatus(-32, wasCanceled = true))
        assertEquals(UsbIpConstants.EPIPE, UrbSession.mapTransferErrorStatus(UsbIpConstants.EPIPE, wasCanceled = false))
    }

    @Test
    fun `active bus session registry triggers stale takeover and respects identity on release`() {
        val registry = ActiveBusSessionRegistry()
        var closedFirst = false
        var closedSecond = false

        assertFalse(registry.registerOrTakeover("1-1", "s1") { closedFirst = true })
        assertFalse(closedFirst)

        assertTrue(registry.registerOrTakeover("1-1", "s2") { closedSecond = true })
        assertTrue(closedFirst)
        assertFalse(closedSecond)

        // Old session releasing late must not evict s2
        registry.release("1-1", "s1")
        var closedThird = false
        assertTrue(registry.registerOrTakeover("1-1", "s3") { closedThird = true })
        assertTrue(closedSecond)
        assertFalse(closedThird)
    }

    @Test
    fun `sony hid report decoding preserves order and active-low touch flag`() {
        val bridge = VirtualInputBridge()
        val ds4Report = ByteArray(64)
        ds4Report[0] = 0x01
        ds4Report[1] = 0x80.toByte()
        ds4Report[2] = 0x00
        ds4Report[5] = 0x20 // Cross / A
        ds4Report[8] = 0xFF.toByte() // L2 full
        ds4Report[35] = 0x00 // touch active (bit 7 == 0)
        val ds4State = bridge.decodeSonyHidReport(ds4Report, isDualSense = false)
        assertTrue(ds4State.buttonA)
        assertEquals(1.0f, ds4State.leftTrigger, 0.01f)
        assertTrue(ds4State.touchActive)

        val dsReport = ByteArray(64)
        dsReport[0] = 0x01
        dsReport[33] = 0x80.toByte() // bit 7 == 1 -> inactive
        assertFalse(DualSenseProfile.isDualSenseTouchActive(dsReport))
        dsReport[33] = 0x01 // bit 7 == 0 -> active
        assertTrue(DualSenseProfile.isDualSenseTouchActive(dsReport))
    }

    @Test
    fun `jitter buffer prime depth and 0x91 fade-in ramp work cleanly`() {
        val buf = IsochronousJitterBuffer(targetQueueDepth = 4, maxQueueDepth = 8, primeDepth = 2)
        buf.push(byteArrayOf(1), 1)
        assertNull(buf.popNext())
        buf.push(byteArrayOf(2), 2)
        assertNotNull(buf.popNext())

        // 8 stereo frames (8 * 4 = 32 bytes) at full amplitude 10000
        val pcm = ByteArray(32)
        for (i in 0 until 16) {
            pcm[i * 2] = (10000 and 0xFF).toByte()
            pcm[i * 2 + 1] = ((10000 ushr 8) and 0xFF).toByte()
        }
        val faded = IsochronousJitterBuffer.applyFadeInPcm16(pcm, fadeFrames = 4, channels = 2)
        assertEquals(pcm.size, faded.size)
        val firstSample = ((faded[1].toInt() shl 8) or (faded[0].toInt() and 0xFF)).toShort().toInt()
        val lastSample = ((faded[31].toInt() shl 8) or (faded[30].toInt() and 0xFF)).toShort().toInt()
        assertEquals(0, firstSample)
        assertEquals(10000, lastSample)
    }

    @Test
    fun `activeBusSessionRegistryClearAllClosesEveryActiveSession`() {
        val registry = ActiveBusSessionRegistry()
        var closedA = false
        var closedB = false
        registry.registerOrTakeover("1-1", "a") { closedA = true }
        registry.registerOrTakeover("1-2", "b") { closedB = true }

        val closedCount = registry.clearAll()
        assertEquals(2, closedCount)
        assertTrue(closedA)
        assertTrue(closedB)
        assertFalse(registry.registerOrTakeover("1-1", "c") {})
    }

    @Test
    fun `endpointBackpressureTrackerIsolatesOutBurstFromInEndpoint`() {
        val tracker = EndpointBackpressureTracker(maxGlobal = 128, maxPerEndpoint = 32, maxBytes = 8 * 1024 * 1024)
        for (seq in 1..32) {
            assertTrue(tracker.tryAcquire(seq, endpoint = 2, direction = UsbIpConstants.USBIP_DIR_OUT, byteCost = 64))
        }
        assertFalse(tracker.tryAcquire(33, endpoint = 2, direction = UsbIpConstants.USBIP_DIR_OUT, byteCost = 64))
        assertTrue(tracker.tryAcquire(100, endpoint = 1, direction = UsbIpConstants.USBIP_DIR_IN, byteCost = 64))
        assertEquals(32, tracker.endpointCount(endpoint = 2, direction = UsbIpConstants.USBIP_DIR_OUT))
        assertEquals(1, tracker.endpointCount(endpoint = 1, direction = UsbIpConstants.USBIP_DIR_IN))
        assertEquals(33, tracker.globalCount())

        tracker.release(1)
        assertEquals(31, tracker.endpointCount(endpoint = 2, direction = UsbIpConstants.USBIP_DIR_OUT))
        assertTrue(tracker.tryAcquire(34, endpoint = 2, direction = UsbIpConstants.USBIP_DIR_OUT, byteCost = 64))

        tracker.clear()
        assertEquals(0, tracker.globalCount())
        assertEquals(0, tracker.totalBytes())
    }

    @Test
    fun `replyWriteQueuePreservesOrderAndTriggersFailureOnStall`() {
        val received = java.util.Collections.synchronizedList(mutableListOf<Int>())
        val okQueue = ReplyWriteQueue<Int>(
            capacity = 8,
            enqueueTimeoutMs = 1000L,
            threadName = "TestReplyQueueOk",
            writer = { received.add(it) },
            onFailure = {}
        )
        for (i in 0 until 20) {
            assertTrue(okQueue.enqueue(i))
        }
        okQueue.close(2000L)
        assertEquals((0 until 20).toList(), received)

        val gate = java.util.concurrent.CountDownLatch(1)
        val failed = java.util.concurrent.CountDownLatch(1)
        val stalled = ReplyWriteQueue<Int>(
            capacity = 1,
            enqueueTimeoutMs = 80L,
            threadName = "TestReplyQueueStall",
            writer = { gate.await(2, java.util.concurrent.TimeUnit.SECONDS) },
            onFailure = { failed.countDown() }
        )
        assertTrue(stalled.enqueue(1))
        assertTrue(stalled.enqueue(2))
        assertFalse(stalled.enqueue(3))
        assertTrue(failed.await(2, java.util.concurrent.TimeUnit.SECONDS))
        gate.countDown()
        stalled.close(2000L)
    }

    @Test
    fun `isTimedOutOutTransferAppliesOnlyToSlowOutTransfers`() {
        assertFalse(UrbSession.isTimedOutOutTransfer(UsbIpConstants.USBIP_DIR_OUT, UrbSession.SLOW_OUT_DRAIN_TIMEOUT_MS - 1))
        assertTrue(UrbSession.isTimedOutOutTransfer(UsbIpConstants.USBIP_DIR_OUT, UrbSession.SLOW_OUT_DRAIN_TIMEOUT_MS))
        assertFalse(UrbSession.isTimedOutOutTransfer(UsbIpConstants.USBIP_DIR_IN, UrbSession.SLOW_OUT_DRAIN_TIMEOUT_MS * 2))
    }

    @Test
    fun `hasAudioClassDeviceDetectsDeviceOrInterfaceAudioClass`() {
        val hidOnly = com.usbanywhere.data.UsbExportedDevice(
            busId = "1-1",
            path = "/dev/bus/usb/001/001",
            busNum = 1,
            devNum = 1,
            speed = 2,
            vendorId = 0x046D,
            productId = 0xC52B,
            deviceClass = 0x00,
            deviceSubclass = 0x00,
            deviceProtocol = 0x00,
            interfaces = listOf(com.usbanywhere.data.UsbInterfaceInfo(0, 0x03, 0, 0))
        )
        val audioByDevice = hidOnly.copy(busId = "1-2", deviceClass = 0x01)
        val audioByInterface = hidOnly.copy(
            busId = "1-3",
            interfaces = listOf(com.usbanywhere.data.UsbInterfaceInfo(0, 0x01, 1, 0))
        )
        assertFalse(UsbIpServerService.hasAudioClassDevice(listOf(hidOnly)))
        assertTrue(UsbIpServerService.hasAudioClassDevice(listOf(hidOnly, audioByDevice)))
        assertTrue(UsbIpServerService.hasAudioClassDevice(listOf(audioByInterface)))
    }
}
