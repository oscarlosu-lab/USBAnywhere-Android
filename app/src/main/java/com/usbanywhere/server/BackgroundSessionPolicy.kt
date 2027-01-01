package com.usbanywhere.server

/**
 * Pure wake-lock renewal policy based on monotonic elapsed realtime.
 *
 * When [extendedEnabled] is false, preserves the 4.0.1 12-hour single-shot limit.
 * When [extendedEnabled] is true, renews in bounded 15-minute leases every 10 minutes
 * so a stalled monitor can never hold the CPU indefinitely.
 */
internal class BackgroundSessionPolicy(private val startedElapsedMs: Long) {

    companion object {
        const val DEFAULT_LIMIT_MS = 12L * 60L * 60L * 1000L
        const val EXTENDED_RENEW_INTERVAL_MS = 10L * 60L * 1000L
        const val EXTENDED_LEASE_MS = 15L * 60L * 1000L
    }

    private var nextRenewAtMs: Long = startedElapsedMs
    private var lastExtendedMode: Boolean? = null

    /**
     * Returns:
     * - a positive timeout (ms) to call `wakeLock.acquire(timeout)`
     * - `0L` to release an active wake lock after the default 12-hour window expires
     * - `null` when no wake-lock change is needed
     */
    fun nextWakeLockTimeoutMs(
        nowElapsedMs: Long,
        extendedEnabled: Boolean,
        currentlyHeld: Boolean
    ): Long? {
        if (extendedEnabled) {
            val modeChanged = lastExtendedMode != true
            if (!modeChanged && currentlyHeld && nowElapsedMs < nextRenewAtMs) {
                return null
            }
            lastExtendedMode = true
            nextRenewAtMs = nowElapsedMs + EXTENDED_RENEW_INTERVAL_MS
            return EXTENDED_LEASE_MS
        }

        val remainingMs = startedElapsedMs + DEFAULT_LIMIT_MS - nowElapsedMs
        val modeChanged = lastExtendedMode != false
        lastExtendedMode = false
        if (remainingMs <= 0L) {
            return if (currentlyHeld) 0L else null
        }
        if (!modeChanged && currentlyHeld) {
            return null
        }
        nextRenewAtMs = startedElapsedMs + DEFAULT_LIMIT_MS
        return remainingMs
    }
}
