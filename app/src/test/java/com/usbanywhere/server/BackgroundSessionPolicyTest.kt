package com.usbanywhere.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundSessionPolicyTest {

    @Test
    fun defaultModeMatchesSingleTwelveHourLimit() {
        val start = 1_000L
        val policy = BackgroundSessionPolicy(start)

        // Initial acquisition equals full 12-hour timeout.
        assertEquals(
            BackgroundSessionPolicy.DEFAULT_LIMIT_MS,
            policy.nextWakeLockTimeoutMs(start, extendedEnabled = false, currentlyHeld = false)
        )
        // While still held and before expiry, do not renew.
        assertNull(
            policy.nextWakeLockTimeoutMs(
                start + 60_000L,
                extendedEnabled = false,
                currentlyHeld = true
            )
        )
        // At 12h expiry, release if held and stay idle once released.
        val expiry = start + BackgroundSessionPolicy.DEFAULT_LIMIT_MS
        assertEquals(0L, policy.nextWakeLockTimeoutMs(expiry, extendedEnabled = false, currentlyHeld = true))
        assertNull(policy.nextWakeLockTimeoutMs(expiry + 1_000L, extendedEnabled = false, currentlyHeld = false))
    }

    @Test
    fun extendedModeRenewsBoundedLeasesEveryTenMinutes() {
        val start = 5_000L
        val policy = BackgroundSessionPolicy(start)

        assertEquals(
            BackgroundSessionPolicy.EXTENDED_LEASE_MS,
            policy.nextWakeLockTimeoutMs(start, extendedEnabled = true, currentlyHeld = false)
        )
        // Before 10 minutes elapse while held: no renewal needed.
        assertNull(
            policy.nextWakeLockTimeoutMs(
                start + BackgroundSessionPolicy.EXTENDED_RENEW_INTERVAL_MS - 1L,
                extendedEnabled = true,
                currentlyHeld = true
            )
        )
        // At 10 minutes: renew for another bounded 15-minute lease.
        val renew1 = start + BackgroundSessionPolicy.EXTENDED_RENEW_INTERVAL_MS
        assertEquals(
            BackgroundSessionPolicy.EXTENDED_LEASE_MS,
            policy.nextWakeLockTimeoutMs(renew1, extendedEnabled = true, currentlyHeld = true)
        )
        // If OS dropped the wake lock early, reacquire immediately.
        assertEquals(
            BackgroundSessionPolicy.EXTENDED_LEASE_MS,
            policy.nextWakeLockTimeoutMs(renew1 + 5_000L, extendedEnabled = true, currentlyHeld = false)
        )
    }

    @Test
    fun togglingExtendedModeTransitionsCleanlyBeforeAndAfterTwelveHours() {
        val start = 0L
        val policy = BackgroundSessionPolicy(start)

        // Start in default mode, then enable extended mode past 12h.
        assertEquals(
            BackgroundSessionPolicy.DEFAULT_LIMIT_MS,
            policy.nextWakeLockTimeoutMs(start, extendedEnabled = false, currentlyHeld = false)
        )
        val after12h = BackgroundSessionPolicy.DEFAULT_LIMIT_MS + 60_000L
        assertEquals(
            BackgroundSessionPolicy.EXTENDED_LEASE_MS,
            policy.nextWakeLockTimeoutMs(after12h, extendedEnabled = true, currentlyHeld = false)
        )
        // Turning extended mode back off after 12h releases the wake lock immediately.
        assertEquals(
            0L,
            policy.nextWakeLockTimeoutMs(after12h + 1_000L, extendedEnabled = false, currentlyHeld = true)
        )

        // Turning extended mode off before 12h restores the remaining default window.
        val p2 = BackgroundSessionPolicy(start)
        assertEquals(
            BackgroundSessionPolicy.EXTENDED_LEASE_MS,
            p2.nextWakeLockTimeoutMs(start, extendedEnabled = true, currentlyHeld = false)
        )
        val atTwoHours = 2L * 60L * 60L * 1000L
        assertEquals(
            BackgroundSessionPolicy.DEFAULT_LIMIT_MS - atTwoHours,
            p2.nextWakeLockTimeoutMs(atTwoHours, extendedEnabled = false, currentlyHeld = true)
        )
    }
}
