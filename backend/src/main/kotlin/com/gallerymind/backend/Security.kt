package com.gallerymind.backend

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Signed stateless HMAC-SHA256 bearer token helper (constant-time signature verification).
 * Format: base64url(deviceId|expiresAtMillis).base64url(hmacSha256)
 */
class TokenManager(private val secret: String) {
    private val keySpec = SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256")
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun issueToken(deviceId: String, ttlMillis: Long = 30L * 24 * 60 * 60 * 1000L, nowMillis: Long = System.currentTimeMillis()): Pair<String, Long> {
        val expiresAt = nowMillis + ttlMillis
        val payload = encoder.encodeToString("$deviceId|$expiresAt".toByteArray(StandardCharsets.UTF_8))
        val sig = sign(payload)
        return "$payload.$sig" to expiresAt
    }

    fun verifyToken(token: String, nowMillis: Long = System.currentTimeMillis()): String? {
        val parts = token.split(".")
        if (parts.size != 2) return null
        val payload = parts[0]
        val providedSig = parts[1]
        val expectedSig = sign(payload)
        if (!MessageDigest.isEqual(
                expectedSig.toByteArray(StandardCharsets.UTF_8),
                providedSig.toByteArray(StandardCharsets.UTF_8)
            )
        ) {
            return null
        }
        val decoded = runCatching { String(decoder.decode(payload), StandardCharsets.UTF_8) }.getOrNull() ?: return null
        val sep = decoded.lastIndexOf('|')
        if (sep <= 0) return null
        val deviceId = decoded.substring(0, sep)
        val expiresAt = decoded.substring(sep + 1).toLongOrNull() ?: return null
        if (expiresAt < nowMillis || deviceId.isBlank()) return null
        return deviceId
    }

    private fun sign(payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(keySpec)
        val raw = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
        return encoder.encodeToString(raw)
    }
}

/**
 * Thread-safe sliding-window per-client rate limiter.
 */
class RateLimiter(
    private val maxRequestsPerMinute: Int,
    private val windowMillis: Long = 60_000L,
) {
    private val hits = ConcurrentHashMap<String, ArrayDeque<Long>>()

    fun allow(clientKey: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val queue = hits.computeIfAbsent(clientKey) { ArrayDeque() }
        synchronized(queue) {
            val cutoff = nowMillis - windowMillis
            while (queue.isNotEmpty() && queue.first() < cutoff) {
                queue.removeFirst()
            }
            if (queue.size >= maxRequestsPerMinute) return false
            queue.addLast(nowMillis)
            return true
        }
    }
}
