package com.usbanywhere.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerNotificationTrackerTest {

    @Test
    fun steadyState_unchangedText_makesZeroIpcCalls() {
        val tracker = ServerNotificationTracker()
        tracker.markInitial("Listening on 3240", notificationsEnabled = true)

        var enabledChecks = 0
        var posts = 0

        val updated = tracker.refreshIfNeeded(
            text = "Listening on 3240",
            areNotificationsEnabled = { enabledChecks++; true },
            post = { posts++; true }
        )

        assertFalse(updated)
        assertEquals(0, enabledChecks)
        assertEquals(0, posts)
    }

    @Test
    fun disabledNotifications_doesNotCacheText_postsOnceReenabled() {
        val tracker = ServerNotificationTracker()
        tracker.markInitial("Listening on 3240 (0)", notificationsEnabled = true)

        var enabled = false
        var enabledChecks = 0
        val posted = mutableListOf<String>()

        assertFalse(
            tracker.refreshIfNeeded(
                text = "Listening on 3240 (1)",
                areNotificationsEnabled = { enabledChecks++; enabled },
                post = { posted.add(it); true }
            )
        )
        assertTrue(posted.isEmpty())
        assertEquals(1, enabledChecks)

        enabled = true
        assertTrue(
            tracker.refreshIfNeeded(
                text = "Listening on 3240 (1)",
                areNotificationsEnabled = { enabledChecks++; enabled },
                post = { posted.add(it); true }
            )
        )
        assertEquals(listOf("Listening on 3240 (1)"), posted)
        assertEquals(2, enabledChecks)

        // Steady state returns to zero IPC checks.
        assertFalse(
            tracker.refreshIfNeeded(
                text = "Listening on 3240 (1)",
                areNotificationsEnabled = { enabledChecks++; enabled },
                post = { posted.add(it); true }
            )
        )
        assertEquals(2, enabledChecks)
        assertEquals(1, posted.size)
    }

    @Test
    fun failedOrThrowingPost_doesNotCacheText_retriesNextTick() {
        val tracker = ServerNotificationTracker()
        tracker.markInitial("Idle", notificationsEnabled = true)

        var attempt = 0
        val delivered = mutableListOf<String>()

        assertFalse(
            tracker.refreshIfNeeded(
                text = "Active 1",
                areNotificationsEnabled = { true },
                post = { attempt++; false }
            )
        )
        assertFalse(
            tracker.refreshIfNeeded(
                text = "Active 1",
                areNotificationsEnabled = { true },
                post = {
                    attempt++
                    throw RuntimeException("simulated notify failure")
                }
            )
        )
        assertTrue(
            tracker.refreshIfNeeded(
                text = "Active 1",
                areNotificationsEnabled = { true },
                post = { attempt++; delivered.add(it); true }
            )
        )

        assertEquals(3, attempt)
        assertEquals(listOf("Active 1"), delivered)
    }

    @Test
    fun markInitialWhileDisabled_postsSameTextOnceEnabled() {
        val tracker = ServerNotificationTracker()
        tracker.markInitial("Listening on 3240", notificationsEnabled = false)

        var enabled = false
        var enabledChecks = 0
        val posted = mutableListOf<String>()

        assertFalse(
            tracker.refreshIfNeeded(
                text = "Listening on 3240",
                areNotificationsEnabled = { enabledChecks++; enabled },
                post = { posted.add(it); true }
            )
        )
        assertTrue(posted.isEmpty())

        enabled = true
        assertTrue(
            tracker.refreshIfNeeded(
                text = "Listening on 3240",
                areNotificationsEnabled = { enabledChecks++; enabled },
                post = { posted.add(it); true }
            )
        )
        assertEquals(listOf("Listening on 3240"), posted)

        assertFalse(
            tracker.refreshIfNeeded(
                text = "Listening on 3240",
                areNotificationsEnabled = { enabledChecks++; enabled },
                post = { posted.add(it); true }
            )
        )
        assertEquals(2, enabledChecks)
    }

    @Test
    fun resetDuringInFlightPost_doesNotRepopulateCache() {
        val tracker = ServerNotificationTracker()
        tracker.markInitial("Initial", notificationsEnabled = true)

        val posted = mutableListOf<String>()
        assertTrue(
            tracker.refreshIfNeeded(
                text = "Updated",
                areNotificationsEnabled = { true },
                post = {
                    tracker.reset()
                    posted.add(it)
                    true
                }
            )
        )
        assertEquals(listOf("Updated"), posted)

        // Because reset() bumped generation mid-flight, "Updated" must NOT be cached.
        assertTrue(
            tracker.refreshIfNeeded(
                text = "Updated",
                areNotificationsEnabled = { true },
                post = {
                    posted.add(it)
                    true
                }
            )
        )
        assertEquals(listOf("Updated", "Updated"), posted)
    }

    @Test
    fun shouldCommitFalse_doesNotCacheText() {
        val tracker = ServerNotificationTracker()
        tracker.markInitial("Initial", notificationsEnabled = true)

        val posted = mutableListOf<String>()
        assertTrue(
            tracker.refreshIfNeeded(
                text = "Stopping",
                areNotificationsEnabled = { true },
                post = { posted.add(it); true },
                shouldCommit = { false }
            )
        )
        assertTrue(
            tracker.refreshIfNeeded(
                text = "Stopping",
                areNotificationsEnabled = { true },
                post = { posted.add(it); true },
                shouldCommit = { true }
            )
        )
        assertEquals(listOf("Stopping", "Stopping"), posted)
    }
}
