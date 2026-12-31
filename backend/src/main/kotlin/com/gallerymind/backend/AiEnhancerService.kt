package com.gallerymind.backend

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.ZoneOffset
import java.util.Locale

/**
 * Optional server-side Gemini API proxy with ContextGuard redaction and
 * deterministic local NLP fallback when GEMINI_API_KEY is not configured.
 */
class AiEnhancerService(
    private val config: BackendConfig,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    fun analyze(request: AnalyzeTextRequest): AnalyzeTextResponse {
        val redaction = TextRedactor.redact(request.ocrText.trim())
        if (config.geminiConfigured) {
            runCatching { callGemini(redaction.redactedText, redaction) }.getOrNull()?.let { return it }
        }
        return deterministicFallback(redaction.redactedText, redaction, request.referenceTimestampMillis)
    }

    private fun callGemini(redactedText: String, redaction: TextRedactor.RedactionResult): AnalyzeTextResponse? {
        val apiKey = config.geminiApiKey ?: return null
        val prompt = """
            Extract structured task info from this redacted screenshot OCR text.
            Return strict JSON with keys: title, description, category (Education|Project|Meetings|Events|Documents|Finance|Personal),
            priority (Low|Medium|High), deadlineIsoDate (YYYY-MM-DD or null), deadlineTime24h (HH:mm or null).
            Never invent missing deadlines or times.
            Text:
            $redactedText
        """.trimIndent()

        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject { put("text", prompt) })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("responseMimeType", "application/json")
                put("temperature", 0.1)
            })
        }

        val uri = URI.create(
            "https://generativelanguage.googleapis.com/v1beta/models/${config.geminiModel}:generateContent"
        )
        val httpReq = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .header("x-goog-api-key", apiKey)
            .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
            .build()

        val resp = httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() !in 200..299) return null

        val root = json.parseToJsonElement(resp.body()).jsonObject
        val textContent = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("content")?.jsonObject
            ?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull ?: return null

        val parsed = json.parseToJsonElement(textContent).jsonObject
        return AnalyzeTextResponse(
            provider = "gemini",
            title = parsed["title"]?.jsonPrimitive?.contentOrNull?.take(80) ?: "Extracted Task",
            description = parsed["description"]?.jsonPrimitive?.contentOrNull?.take(240).orEmpty(),
            category = parsed["category"]?.jsonPrimitive?.contentOrNull ?: "Documents",
            priority = parsed["priority"]?.jsonPrimitive?.contentOrNull ?: "Medium",
            deadlineIsoDate = parsed["deadlineIsoDate"]?.jsonPrimitive?.contentOrNull?.takeIf { it != "null" },
            deadlineTime24h = parsed["deadlineTime24h"]?.jsonPrimitive?.contentOrNull?.takeIf { it != "null" },
            sensitiveRedacted = redaction.wasRedacted,
            redactedTypes = redaction.detectedTypes
        )
    }

    internal fun deterministicFallback(
        text: String,
        redaction: TextRedactor.RedactionResult,
        refMillis: Long,
    ): AnalyzeTextResponse {
        val lower = text.lowercase(Locale.ENGLISH)
        val refDate = Instant.ofEpochMilli(refMillis).atZone(ZoneOffset.UTC).toLocalDate()
        val category = when {
            listOf("assignment", "exam", "lab", "college", "timetable", "quiz").any { it in lower } -> "Education"
            listOf("project", "review", "sprint", "slides").any { it in lower } -> "Project"
            listOf("meeting", "call", "standup", "interview").any { it in lower } -> "Meetings"
            listOf("seminar", "workshop", "event", "register").any { it in lower } -> "Events"
            listOf("payment", "fee", "invoice", "bank", "upi").any { it in lower } -> "Finance"
            else -> "Documents"
        }
        val priority = when {
            listOf("urgent", "deadline", "assignment", "exam", "final", "due", "on or before").any { it in lower } -> "High"
            listOf("optional", "fyi").any { it in lower } -> "Low"
            else -> "Medium"
        }
        val firstLine = text.lines().map { it.trim() }.firstOrNull { it.length >= 4 } ?: "$category Item"
        val title = firstLine
            .replace(Regex("""^(?:submit|upload|complete)\s+(?:the\s+)?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:on or before|before|due|by).*$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .take(60)
            .replaceFirstChar { it.titlecase(Locale.ENGLISH) }

        val dateIso = extractIsoDate(text, refDate)
        val time24 = extractTime24(text)

        return AnalyzeTextResponse(
            provider = "local-fallback",
            title = title.ifBlank { "$category Item" },
            description = text.replace("\n", " ").take(200),
            category = category,
            priority = priority,
            deadlineIsoDate = dateIso,
            deadlineTime24h = time24,
            sensitiveRedacted = redaction.wasRedacted,
            redactedTypes = redaction.detectedTypes
        )
    }

    fun detectConflicts(events: List<EventDto>): List<ConflictItemDto> {
        val active = events.filter { !it.isDeleted && it.endMillis > it.startMillis }
            .sortedBy { it.startMillis }
        val result = mutableListOf<ConflictItemDto>()
        for (i in active.indices) {
            for (j in i + 1 until active.size) {
                val a = active[i]
                val b = active[j]
                if (b.startMillis < a.endMillis) {
                    val overlapStart = maxOf(a.startMillis, b.startMillis)
                    val overlapEnd = minOf(a.endMillis, b.endMillis)
                    val mins = (overlapEnd - overlapStart) / 60_000L
                    if (mins > 0) {
                        result.add(
                            ConflictItemDto(
                                firstEventId = a.id,
                                firstTitle = a.title,
                                secondEventId = b.id,
                                secondTitle = b.title,
                                overlapMinutes = mins,
                                overlapStartMillis = overlapStart,
                                overlapEndMillis = overlapEnd
                            )
                        )
                    }
                } else break
            }
        }
        return result
    }

    private val monthMap = mapOf(
        "jan" to Month.JANUARY, "january" to Month.JANUARY,
        "feb" to Month.FEBRUARY, "february" to Month.FEBRUARY,
        "mar" to Month.MARCH, "march" to Month.MARCH,
        "apr" to Month.APRIL, "april" to Month.APRIL,
        "may" to Month.MAY, "jun" to Month.JUNE, "june" to Month.JUNE,
        "jul" to Month.JULY, "july" to Month.JULY,
        "aug" to Month.AUGUST, "august" to Month.AUGUST,
        "sep" to Month.SEPTEMBER, "september" to Month.SEPTEMBER,
        "oct" to Month.OCTOBER, "october" to Month.OCTOBER,
        "nov" to Month.NOVEMBER, "november" to Month.NOVEMBER,
        "dec" to Month.DECEMBER, "december" to Month.DECEMBER
    )

    private fun extractIsoDate(text: String, refDate: LocalDate): String? {
        Regex("""\b(\d{1,2})\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)(?:\s+(\d{4}))?\b""", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val d = m.groupValues[1].toIntOrNull() ?: return@let
                val mo = monthMap[m.groupValues[2].lowercase(Locale.ENGLISH)] ?: return@let
                val y = m.groupValues[3].toIntOrNull() ?: refDate.year
                return runCatching { LocalDate.of(y, mo, d).toString() }.getOrNull()
            }
        Regex("""\b(\d{1,2})[/\-](\d{1,2})[/\-](\d{4})\b""").find(text)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val y = m.groupValues[3].toIntOrNull() ?: return@let
            return runCatching { LocalDate.of(y, mo, d).toString() }.getOrNull()
        }
        if (Regex("""\btomorrow\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            return refDate.plusDays(1).toString()
        }
        return null
    }

    private fun extractTime24(text: String): String? {
        Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@let
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val pm = m.groupValues[3].equals("pm", ignoreCase = true)
            if (h in 1..12 && min in 0..59) {
                val h24 = when {
                    pm && h < 12 -> h + 12
                    !pm && h == 12 -> 0
                    else -> h
                }
                return LocalTime.of(h24, min).toString()
            }
        }
        return null
    }
}
