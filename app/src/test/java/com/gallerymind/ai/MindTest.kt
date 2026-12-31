package com.gallerymind.ai

import com.gallerymind.ai.data.entity.ScreenshotAnalysisEntity
import com.gallerymind.ai.data.entity.TaskEntity
import org.junit.Assert.*
import org.junit.Test

class MindTest {
    private val sample = ScreenshotAnalysisEntity(mediaId = 12, extractedText = "Exam",
        normalizedText = "Exam", hasSensitiveInfo = true, sensitiveTypes = "Face, Email")

    @Test fun privateResultsStayGeneric() {
        for (prompt in listOf("Find exam", "Faces", "Show emails", "Private scans")) {
            val result = answer(prompt, listOf(sample), emptyList())
            assertEquals(listOf(12L), result.scanIds)
            assertFalse(result.text.contains("Exam"))
        }
        assertTrue(answer("Phones", listOf(sample), emptyList()).scanIds.isEmpty())
    }

    @Test fun deadlinesExcludeCompletedTasks() {
        val open = TaskEntity(title = "Private", dueDateMillis = 1L)
        val reply = answer("My deadlines", emptyList(), listOf(open, open.copy(isCompleted = true)))
        assertTrue(reply.tasks)
        assertTrue(reply.text.startsWith("1 open tasks, 1 overdue"))
        assertFalse(reply.text.contains(open.title))
    }
}
