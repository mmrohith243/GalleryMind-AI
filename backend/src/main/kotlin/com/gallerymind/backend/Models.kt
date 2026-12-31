package com.gallerymind.backend

import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val status: String,
    val version: String,
    val database: String,
    val geminiConfigured: Boolean,
    val timestampMillis: Long,
)

@Serializable
data class ErrorResponse(
    val error: String,
    val code: String,
)

@Serializable
data class DeviceAuthRequest(
    val deviceId: String,
    val displayName: String = "",
    val role: String = "Student",
)

@Serializable
data class DeviceAuthResponse(
    val deviceId: String,
    val token: String,
    val expiresAtMillis: Long,
)

@Serializable
data class TaskDto(
    val id: Long,
    val title: String,
    val description: String = "",
    val category: String = "Education",
    val priority: String = "Medium",
    val dueDateMillis: Long? = null,
    val hasTime: Boolean = true,
    val isCompleted: Boolean = false,
    val isPinned: Boolean = false,
    val reminderLabel: String = "None",
    val notes: String = "",
    val isDeleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class EventDto(
    val id: Long,
    val title: String,
    val description: String = "",
    val category: String = "Meetings",
    val startMillis: Long,
    val endMillis: Long,
    val location: String = "",
    val isDeleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class SyncRequest(
    val lastSyncedAtMillis: Long = 0L,
    val tasks: List<TaskDto> = emptyList(),
    val events: List<EventDto> = emptyList(),
)

@Serializable
data class SyncResponse(
    val serverTimeMillis: Long,
    val tasks: List<TaskDto>,
    val events: List<EventDto>,
    val mergedTaskCount: Int,
    val mergedEventCount: Int,
)

@Serializable
data class AnalyzeTextRequest(
    val ocrText: String,
    val referenceTimestampMillis: Long = System.currentTimeMillis(),
    val consentGranted: Boolean = false,
)

@Serializable
data class AnalyzeTextResponse(
    val provider: String, // "gemini" | "local-fallback"
    val title: String,
    val description: String,
    val category: String,
    val priority: String,
    val deadlineIsoDate: String? = null,
    val deadlineTime24h: String? = null,
    val sensitiveRedacted: Boolean = false,
    val redactedTypes: List<String> = emptyList(),
)

@Serializable
data class ConflictCheckRequest(
    val events: List<EventDto> = emptyList(),
)

@Serializable
data class ConflictItemDto(
    val firstEventId: Long,
    val firstTitle: String,
    val secondEventId: Long,
    val secondTitle: String,
    val overlapMinutes: Long,
    val overlapStartMillis: Long,
    val overlapEndMillis: Long,
)

@Serializable
data class ConflictCheckResponse(
    val conflicts: List<ConflictItemDto>,
)
