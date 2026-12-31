package com.gallerymind.backend

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class BackendIntegrationTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun testConfig(rateLimit: Int = 60) = BackendConfig(
        host = "127.0.0.1",
        port = 8080,
        sqliteDbPath = ":memory:",
        tokenSecret = "unit-test-secret-with-at-least-32-chars",
        geminiApiKey = null,
        geminiModel = "gemini-2.0-flash",
        rateLimitPerMinute = rateLimit
    )

    @Test
    fun healthAndAuthEnforcementWork() = testApplication {
        val db = BackendDatabase(":memory:")
        application { configureBackend(testConfig(), db) }

        val healthResp = client.get("/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)
        val health = json.decodeFromString<HealthResponse>(healthResp.bodyAsText())
        assertEquals("ok", health.status)
        assertEquals("ok", health.database)
        assertFalse(health.geminiConfigured)

        // Protected route without token -> 401
        val unauth = client.get("/api/v1/tasks")
        assertEquals(HttpStatusCode.Unauthorized, unauth.status)

        // Bad token -> 401
        val badAuth = client.get("/api/v1/tasks") {
            header(HttpHeaders.Authorization, "Bearer invalid.token")
        }
        assertEquals(HttpStatusCode.Unauthorized, badAuth.status)

        // Invalid deviceId -> 400
        val badDevice = client.post("/api/v1/auth/device") {
            contentType(ContentType.Application.Json)
            setBody("""{"deviceId":"ab"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badDevice.status)
        db.close()
    }

    @Test
    fun tasksCrudIsIsolatedPerDeviceAndSyncUsesLastWriteWins() = testApplication {
        val db = BackendDatabase(":memory:")
        application { configureBackend(testConfig(), db) }

        val authAResp = client.post("/api/v1/auth/device") {
            contentType(ContentType.Application.Json)
            setBody("""{"deviceId":"device-alpha-01","displayName":"Rohit","role":"Student"}""")
        }
        assertEquals(HttpStatusCode.OK, authAResp.status)
        val tokenA = json.decodeFromString<DeviceAuthResponse>(authAResp.bodyAsText()).token

        val authBResp = client.post("/api/v1/auth/device") {
            contentType(ContentType.Application.Json)
            setBody("""{"deviceId":"device-beta-02","displayName":"Priya","role":"Student"}""")
        }
        val tokenB = json.decodeFromString<DeviceAuthResponse>(authBResp.bodyAsText()).token

        // Create task for device A
        val createResp = client.post("/api/v1/tasks") {
            header(HttpHeaders.Authorization, "Bearer $tokenA")
            contentType(ContentType.Application.Json)
            setBody("""{"id":1,"title":"Computer Vision Assignment","category":"Education","priority":"High","updatedAt":1000}""")
        }
        assertEquals(HttpStatusCode.Created, createResp.status)

        // Device B cannot see Device A's task
        val bTasks = json.decodeFromString<List<TaskDto>>(
            client.get("/api/v1/tasks") {
                header(HttpHeaders.Authorization, "Bearer $tokenB")
            }.bodyAsText()
        )
        assertTrue(bTasks.isEmpty())

        // Update task for device A
        val putResp = client.put("/api/v1/tasks/1") {
            header(HttpHeaders.Authorization, "Bearer $tokenA")
            contentType(ContentType.Application.Json)
            setBody("""{"id":1,"title":"CV Assignment Updated","isCompleted":true}""")
        }
        assertEquals(HttpStatusCode.OK, putResp.status)

        // Stale sync push (updatedAt=100) must NOT overwrite newer server row
        val syncResp = client.post("/api/v1/sync") {
            header(HttpHeaders.Authorization, "Bearer $tokenA")
            contentType(ContentType.Application.Json)
            setBody("""{"lastSyncedAtMillis":0,"tasks":[{"id":1,"title":"STALE OLD","updatedAt":100}]}""")
        }
        assertEquals(HttpStatusCode.OK, syncResp.status)
        val synced = json.decodeFromString<SyncResponse>(syncResp.bodyAsText())
        assertEquals("CV Assignment Updated", synced.tasks.first().title)
        assertTrue(synced.tasks.first().isCompleted)

        // Delete task for device A
        val delResp = client.delete("/api/v1/tasks/1") {
            header(HttpHeaders.Authorization, "Bearer $tokenA")
        }
        assertEquals(HttpStatusCode.OK, delResp.status)
        val aAfterDel = json.decodeFromString<List<TaskDto>>(
            client.get("/api/v1/tasks") {
                header(HttpHeaders.Authorization, "Bearer $tokenA")
            }.bodyAsText()
        )
        assertTrue(aAfterDel.isEmpty())
        db.close()
    }

    @Test
    fun aiAnalyzeRequiresConsentAndRedactsSensitiveData() = testApplication {
        val db = BackendDatabase(":memory:")
        application { configureBackend(testConfig(), db) }

        val token = json.decodeFromString<DeviceAuthResponse>(
            client.post("/api/v1/auth/device") {
                contentType(ContentType.Application.Json)
                setBody("""{"deviceId":"device-ai-test-01"}""")
            }.bodyAsText()
        ).token

        // Missing consent -> 400
        val noConsent = client.post("/api/v1/ai/analyze") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"ocrText":"Submit CV assignment on 18 January 2027 at 5 PM","consentGranted":false}""")
        }
        assertEquals(HttpStatusCode.BadRequest, noConsent.status)

        // With consent & sensitive OTP/PAN/UPI -> redacted before analysis
        val okResp = client.post("/api/v1/ai/analyze") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                """{"ocrText":"Submit CV assignment on 18 January 2027 at 5 PM. OTP code is 482913. PAN ABCDE1234F. UPI user@okaxis","consentGranted":true}"""
            )
        }
        assertEquals(HttpStatusCode.OK, okResp.status)
        val parsed = json.decodeFromString<AnalyzeTextResponse>(okResp.bodyAsText())
        assertEquals("local-fallback", parsed.provider)
        assertEquals("Education", parsed.category)
        assertEquals("2027-01-18", parsed.deadlineIsoDate)
        assertEquals("17:00", parsed.deadlineTime24h)
        assertTrue(parsed.sensitiveRedacted)
        assertTrue(parsed.redactedTypes.contains("OTP"))
        assertTrue(parsed.redactedTypes.contains("PAN ID"))
        assertTrue(parsed.redactedTypes.contains("UPI"))
        assertFalse(parsed.description.contains("482913"))
        assertFalse(parsed.description.contains("ABCDE1234F"))
        db.close()
    }

    @Test
    fun conflictEndpointAndRateLimiterWork() = testApplication {
        val db = BackendDatabase(":memory:")
        application { configureBackend(testConfig(rateLimit = 5), db) }

        val token = json.decodeFromString<DeviceAuthResponse>(
            client.post("/api/v1/auth/device") {
                contentType(ContentType.Application.Json)
                setBody("""{"deviceId":"device-rate-01"}""")
            }.bodyAsText()
        ).token

        val s1 = LocalDateTime.of(2027, 1, 17, 10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val e1 = LocalDateTime.of(2027, 1, 17, 11, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val s2 = LocalDateTime.of(2027, 1, 17, 10, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val e2 = LocalDateTime.of(2027, 1, 17, 11, 30).toInstant(ZoneOffset.UTC).toEpochMilli()

        val conflictResp = client.post("/api/v1/ai/conflicts") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                """{"events":[
                    {"id":1,"title":"Meeting","startMillis":$s1,"endMillis":$e1},
                    {"id":2,"title":"Seminar","startMillis":$s2,"endMillis":$e2}
                ]}"""
            )
        }
        assertEquals(HttpStatusCode.OK, conflictResp.status)
        val obj = json.parseToJsonElement(conflictResp.bodyAsText()).jsonObject
        val first = obj["conflicts"]!!.jsonArray.first().jsonObject
        assertEquals("30", first["overlapMinutes"]!!.jsonPrimitive.content)

        // Exceed rate limit of 5 req/min -> 429
        var hit429 = false
        repeat(6) {
            if (client.get("/health").status == HttpStatusCode.TooManyRequests) hit429 = true
        }
        assertTrue(hit429)
        db.close()
    }
}
