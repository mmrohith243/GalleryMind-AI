package com.gallerymind.backend

import java.security.SecureRandom
import java.util.Base64

data class BackendConfig(
    val host: String,
    val port: Int,
    val sqliteDbPath: String,
    val tokenSecret: String,
    val geminiApiKey: String?,
    val geminiModel: String,
    val rateLimitPerMinute: Int,
    val maxBodyBytes: Long = 256L * 1024L,
) {
    val geminiConfigured: Boolean get() = !geminiApiKey.isNullOrBlank()

    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): BackendConfig {
            val port = env["PORT"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 8080
            val host = env["HOST"]?.takeIf { it.isNotBlank() } ?: "0.0.0.0"
            val dbPath = env["SQLITE_DB_PATH"]?.takeIf { it.isNotBlank() } ?: "data/gallerymind_backend.db"
            val configuredSecret = env["BACKEND_TOKEN_SECRET"]?.takeIf { it.length >= 16 }
            val secret = configuredSecret ?: generateEphemeralSecret()
            val geminiKey = env["GEMINI_API_KEY"]?.trim()?.takeIf { it.isNotEmpty() }
            val geminiModel = env["GEMINI_MODEL"]?.trim()?.takeIf { it.isNotEmpty() } ?: "gemini-2.0-flash"
            val rateLimit = env["RATE_LIMIT_PER_MIN"]?.toIntOrNull()?.takeIf { it in 5..1000 } ?: 60
            return BackendConfig(
                host = host,
                port = port,
                sqliteDbPath = dbPath,
                tokenSecret = secret,
                geminiApiKey = geminiKey,
                geminiModel = geminiModel,
                rateLimitPerMinute = rateLimit
            )
        }

        private fun generateEphemeralSecret(): String {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
