package com.smsforwarder.app.forwarding

import com.smsforwarder.app.security.AndroidCryptoEngine
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * High-speed, lock-free sliding-window deduplication filter using SHA-256 digests.
 * Neither raw sender numbers nor OTP message bodies are retained in memory.
 */
class DuplicateDetector(
    private val windowDurationMs: Long = 300_000L // 5 minutes sliding window
) {
    private val seenMessageCache = ConcurrentHashMap<String, Long>()
    private val digestThreadLocal = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }

    @Synchronized
    fun isDuplicate(sender: String, body: String, timestampMillis: Long): Boolean {
        val now = System.currentTimeMillis()
        if (seenMessageCache.size > 64) {
            cleanupStaleEntries(now)
        }

        val key = sha256Fingerprint("${sender.trim()}|$body|${timestampMillis / 30_000L}")
        val lastSeen = seenMessageCache[key]

        if (lastSeen != null && (now - lastSeen) < windowDurationMs) {
            return true
        }

        seenMessageCache[key] = now
        return false
    }

    private fun sha256Fingerprint(input: String): String {
        val md = digestThreadLocal.get()!!
        md.reset()
        val digest = md.digest(input.toByteArray(StandardCharsets.UTF_8))
        return AndroidCryptoEngine.bytesToHex(digest)
    }

    private fun cleanupStaleEntries(now: Long) {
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
