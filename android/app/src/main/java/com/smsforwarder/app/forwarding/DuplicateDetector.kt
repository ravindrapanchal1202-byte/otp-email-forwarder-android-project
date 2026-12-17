package com.smsforwarder.app.forwarding

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe sliding-window deduplication filter using SHA-256 digests.
 * Neither raw sender numbers nor OTP message bodies are retained in memory.
 */
class DuplicateDetector(
    private val windowDurationMs: Long = 300_000L // 5 minutes sliding window
) {
    private val seenMessageCache = ConcurrentHashMap<String, Long>()

    @Synchronized
    fun isDuplicate(sender: String, body: String, timestampMillis: Long): Boolean {
        cleanupStaleEntries()

        val key = sha256Fingerprint("${sender.trim()}|$body|${timestampMillis / 30_000L}")

        val lastSeen = seenMessageCache[key]
        val now = System.currentTimeMillis()

        if (lastSeen != null && (now - lastSeen) < windowDurationMs) {
            return true
        }

        seenMessageCache[key] = now
        return false
    }

    private fun sha256Fingerprint(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun cleanupStaleEntries() {
        val now = System.currentTimeMillis()
        val iterator = seenMessageCache.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value > windowDurationMs) {
                iterator.remove()
            }
        }
    }

    fun clear() {
        seenMessageCache.clear()
    }
}
