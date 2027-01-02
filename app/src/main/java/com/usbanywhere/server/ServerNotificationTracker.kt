package com.usbanywhere.server

/**
 * Thread-safe tracker for the foreground server notification text.
 *
 * Avoids Binder IPC calls in steady state when the text is unchanged, while never caching
 * text that could not be posted (for example, while notifications are disabled or if notify fails).
 */
internal class ServerNotificationTracker {
    private var lastPostedText: String? = null
    private var generation: Long = 0L

    @Synchronized
    fun markInitial(text: String, notificationsEnabled: Boolean) {
        generation++
        lastPostedText = if (notificationsEnabled) text else null
    }

    @Synchronized
    fun reset() {
        generation++
        lastPostedText = null
    }

    fun refreshIfNeeded(
        text: String,
        areNotificationsEnabled: () -> Boolean,
        post: (String) -> Boolean,
        shouldCommit: () -> Boolean = { true }
    ): Boolean {
        val capturedGeneration: Long
        synchronized(this) {
            if (text == lastPostedText) return false
            capturedGeneration = generation
        }

        if (!areNotificationsEnabled()) return false

        val posted = try {
            post(text)
        } catch (_: Exception) {
            false
        }
        if (!posted) return false

        synchronized(this) {
            if (generation == capturedGeneration && shouldCommit()) {
                lastPostedText = text
            }
        }
        return true
    }
}
