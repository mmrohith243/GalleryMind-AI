package com.gallerymind.backend

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.contentLength
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json

fun main() {
    val config = BackendConfig.fromEnv()
    val db = BackendDatabase(config.sqliteDbPath)
    println("Starting GalleryMind AI Backend on http://${config.host}:${config.port} (geminiConfigured=${config.geminiConfigured})")
    embeddedServer(Netty, host = config.host, port = config.port) {
        configureBackend(config, db)
    }.start(wait = true)
}

fun Application.configureBackend(
    config: BackendConfig,
    database: BackendDatabase,
    aiService: AiEnhancerService = AiEnhancerService(config),
) {
    val tokenManager = TokenManager(config.tokenSecret)
    val rateLimiter = RateLimiter(config.rateLimitPerMinute)
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("X-Frame-Options", "DENY")
        header("Referrer-Policy", "no-referrer")
    }

    install(CORS) {
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Delete)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        anyHost()
    }

    install(ContentNegotiation) {
        json(json)
    }

    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid JSON request body", "BAD_REQUEST"))
        }
        exception<IllegalArgumentException> { call, cause ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse(cause.message ?: "Invalid input", "INVALID_INPUT"))
        }
        exception<Throwable> { call, _ ->
            // Never leak internal stack traces or secrets
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("Internal server error", "INTERNAL_ERROR"))
        }
    }

    // Request payload cap + sliding-window rate limiting
    intercept(ApplicationCallPipeline.Plugins) {
        val len = call.request.contentLength()
        if (len != null && len > config.maxBodyBytes) {
            call.respond(HttpStatusCode.PayloadTooLarge, ErrorResponse("Payload exceeds 256 KB limit", "PAYLOAD_TOO_LARGE"))
            finish()
            return@intercept
        }
        val clientKey = call.request.headers["X-Forwarded-For"]?.substringBefore(",")?.trim()
            ?: call.request.origin.remoteAddress
        if (!rateLimiter.allow(clientKey)) {
            call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("Rate limit exceeded. Try again shortly.", "RATE_LIMITED"))
            finish()
            return@intercept
        }
    }

    suspend fun ApplicationCall.requireDeviceId(): String? {
        val authHeader = request.headers[HttpHeaders.Authorization]
        val token = authHeader?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
        val deviceId = token?.let { tokenManager.verifyToken(it) }
        if (deviceId == null) {
            respond(HttpStatusCode.Unauthorized, ErrorResponse("Missing or invalid bearer token", "UNAUTHORIZED"))
            return null
        }
        return deviceId
    }

    routing {
        get("/health") {
            val dbOk = database.isHealthy()
            call.respond(
                if (dbOk) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable,
                HealthResponse(
                    status = if (dbOk) "ok" else "degraded",
                    version = "1.0.0",
                    database = if (dbOk) "ok" else "unavailable",
                    geminiConfigured = config.geminiConfigured,
                    timestampMillis = System.currentTimeMillis()
                )
            )
        }

        route("/api/v1") {
            // Anonymous device registration (no mandatory login/email)
            post("/auth/device") {
                val req = call.receive<DeviceAuthRequest>()
                val deviceId = req.deviceId.trim()
                if (deviceId.length < 6 || deviceId.length > 128 || !deviceId.matches(Regex("[A-Za-z0-9._-]+"))) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("deviceId must be 6-128 alphanumeric/._- chars", "INVALID_DEVICE_ID"))
                    return@post
                }
                database.upsertDevice(deviceId, req.displayName, req.role)
                val (token, exp) = tokenManager.issueToken(deviceId)
                call.respond(HttpStatusCode.OK, DeviceAuthResponse(deviceId, token, exp))
            }

            // Tasks CRUD
            get("/tasks") {
                val deviceId = call.requireDeviceId() ?: return@get
                call.respond(database.listTasks(deviceId))
            }
            post("/tasks") {
                val deviceId = call.requireDeviceId() ?: return@post
                val task = call.receive<TaskDto>()
                if (task.title.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("Task title is required", "INVALID_TITLE"))
                    return@post
                }
                val saved = task.copy(updatedAt = maxOf(task.updatedAt, System.currentTimeMillis()))
                database.upsertTaskLastWriteWins(deviceId, saved)
                call.respond(HttpStatusCode.Created, saved)
            }
            put("/tasks/{id}") {
                val deviceId = call.requireDeviceId() ?: return@put
                val id = call.parameters["id"]?.toLongOrNull()
                if (id == null) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid task id", "INVALID_ID"))
                    return@put
                }
                val task = call.receive<TaskDto>().copy(id = id, updatedAt = System.currentTimeMillis())
                if (task.title.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("Task title is required", "INVALID_TITLE"))
                    return@put
                }
                database.upsertTaskLastWriteWins(deviceId, task)
                call.respond(HttpStatusCode.OK, task)
            }
            delete("/tasks/{id}") {
                val deviceId = call.requireDeviceId() ?: return@delete
                val id = call.parameters["id"]?.toLongOrNull()
                if (id == null) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid task id", "INVALID_ID"))
                    return@delete
                }
                val deleted = database.deleteTask(deviceId, id)
                call.respond(if (deleted) HttpStatusCode.OK else HttpStatusCode.NotFound, mapOf("deleted" to deleted))
            }

            // Events CRUD
            get("/events") {
                val deviceId = call.requireDeviceId() ?: return@get
                call.respond(database.listEvents(deviceId))
            }
            post("/events") {
                val deviceId = call.requireDeviceId() ?: return@post
                val event = call.receive<EventDto>()
                if (event.title.isBlank() || event.endMillis <= event.startMillis) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("Valid title and endMillis > startMillis required", "INVALID_EVENT"))
                    return@post
                }
                val saved = event.copy(updatedAt = maxOf(event.updatedAt, System.currentTimeMillis()))
                database.upsertEventLastWriteWins(deviceId, saved)
                call.respond(HttpStatusCode.Created, saved)
            }
            delete("/events/{id}") {
                val deviceId = call.requireDeviceId() ?: return@delete
                val id = call.parameters["id"]?.toLongOrNull()
                if (id == null) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("Invalid event id", "INVALID_ID"))
                    return@delete
                }
                val deleted = database.deleteEvent(deviceId, id)
                call.respond(if (deleted) HttpStatusCode.OK else HttpStatusCode.NotFound, mapOf("deleted" to deleted))
            }

            // Bidirectional Sync
            post("/sync") {
                val deviceId = call.requireDeviceId() ?: return@post
                val req = call.receive<SyncRequest>()
                call.respond(database.sync(deviceId, req))
            }

            // Optional Gemini AI Proxy (consent-gated + server-side ContextGuard PII redaction!)
            post("/ai/analyze") {
                call.requireDeviceId() ?: return@post
                val req = call.receive<AnalyzeTextRequest>()
                if (!req.consentGranted) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        ErrorResponse("Explicit user consent (consentGranted=true) is required before external AI analysis.", "CONSENT_REQUIRED")
                    )
                    return@post
                }
                if (req.ocrText.isBlank()) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("ocrText cannot be empty", "EMPTY_TEXT"))
                    return@post
                }
                val result = aiService.analyze(req)
                call.respond(HttpStatusCode.OK, result)
            }

            // Server-side Schedule Conflict check
            post("/ai/conflicts") {
                call.requireDeviceId() ?: return@post
                val req = call.receive<ConflictCheckRequest>()
                call.respond(ConflictCheckResponse(aiService.detectConflicts(req.events)))
            }
        }
    }
}
