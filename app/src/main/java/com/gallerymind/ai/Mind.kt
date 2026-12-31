package com.gallerymind.ai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gallerymind.ai.data.entity.ScreenshotAnalysisEntity
import com.gallerymind.ai.data.entity.TaskEntity
import com.gallerymind.ai.ui.GalleryMindViewModel
import kotlinx.coroutines.*
import java.text.DateFormat

internal data class Reply(val text: String, val scanIds: List<Long> = emptyList(), val tasks: Boolean = false)
private data class Turn(val question: String, val answer: Reply)

internal fun answer(question: String, scans: List<ScreenshotAnalysisEntity>, tasks: List<TaskEntity>): Reply {
    val q = question.trim().lowercase().trimEnd('?')
    if (q in listOf("hi", "hello", "help", "hey")) {
        return Reply("Try “Find exam”, “Show emails”, “My deadlines” or “How many private scans?”")
    }
    if (!q.startsWith("find ") && !q.startsWith("search ") &&
        Regex("""\b(tasks?|deadlines?|due|overdue|pending)\b""").containsMatchIn(q)) {
        val open = tasks.filterNot { it.isCompleted }
        val now = System.currentTimeMillis()
        val dated = open.mapNotNull { it.dueDateMillis }.sorted()
        val next = dated.firstOrNull { it >= now }?.let {
            " Next deadline on " + DateFormat.getDateInstance().format(java.util.Date(it)) + "."
        }.orEmpty()
        return Reply("${open.size} open tasks, ${dated.count { it < now }} overdue.$next", tasks = true)
    }
    val term = q.replaceFirst(Regex("""^(?:find|search|show|look up)(?: me)?(?: for)?\s+"""), "").trim()
    val type = when {
        Regex("""\b(faces?|people)\b""").containsMatchIn(term) -> "Face"
        Regex("""\b(passwords?|passwd|pwd)\b""").containsMatchIn(term) -> "Password"
        Regex("""\b(phones?|mobiles?|numbers?)\b""").containsMatchIn(term) -> "Phone"
        Regex("""\be-?mails?\b""").containsMatchIn(term) -> "Email"
        else -> null
    }
    val privateOnly = "private" in term || "sensitive" in term
    if (term.isBlank()) return Reply("Enter a word to search your scans.")
    val matches = scans.filter {
        when {
            type != null -> type in it.sensitiveTypes.split(", ")
            privateOnly -> it.hasSensitiveInfo
            term in listOf("all", "scans", "recent scans") -> true
            else -> it.normalizedText.contains(term, true) || it.imageLabels.contains(term, true) ||
                it.detectedCategory.contains(term, true)
        }
    }
    if (matches.isEmpty()) return Reply("No matching scans. Scan an image first or try a shorter keyword.")
    val extra = if (matches.size > 5) " Showing the latest five." else ""
    return Reply("Matching scans: ${matches.size}.$extra", matches.take(5).map { it.mediaId })
}

// Scoped to this navigation entry. Chat text stays in memory only.
internal class MindSession : ViewModel() {
    private val history = mutableStateListOf<Turn>()
    private var busy by mutableStateOf(false)

    private fun ask(raw: String, vm: GalleryMindViewModel) {
        if (busy || raw.isBlank()) return
        busy = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val active = vm.allMedia.value.mapTo(hashSetOf()) { it.id }
                    answer(raw, vm.analyses.value.filter { it.mediaId in active }, vm.tasks.value)
                }
                if (history.size >= 30) history.removeAt(0)
                history.add(Turn(raw, result))
            } finally { busy = false }
        }
    }

    @Composable
    fun Content(vm: GalleryMindViewModel, back: () -> Unit, scan: (Long) -> Unit, review: () -> Unit, tasks: () -> Unit) {
        var draft by remember { mutableStateOf("") }
        val list = rememberLazyListState()
        fun send() {
            if (!busy && draft.isNotBlank()) {
                ask(draft.trim(), vm)
                draft = ""
            }
        }
        LaunchedEffect(history.lastOrNull(), busy) {
            if (history.isNotEmpty()) list.scrollToItem(history.size)
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading("Mind AI", back)
                Spacer(Modifier.weight(1f))
                TextButton(enabled = !busy, onClick = { history.clear(); draft = "" }) { Text("Clear") }
            }
            LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("Offline assistant", style = MaterialTheme.typography.titleMedium)
                    Text("Ask about tasks or search scanned photos. Try “Find notes”.")
                    TextButton(onClick = review) { Text("Review private scans") }
                }
                items(history) { turn ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(Modifier.align(Alignment.End), shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(turn.question, Modifier.padding(14.dp))
                        }
                        Card {
                            Column(Modifier.padding(14.dp)) {
                                Text(turn.answer.text)
                                if (turn.answer.tasks) TextButton(onClick = tasks) { Text("Open tasks") }
                                turn.answer.scanIds.forEachIndexed { index, id ->
                                    TextButton(onClick = { scan(id) }) { Text("Open result ${index + 1}") }
                                }
                            }
                        }
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("My deadlines", "Private scans", "Faces", "Emails", "Phone numbers").forEach { prompt ->
                    SuggestionChip(onClick = { ask(prompt, vm) }, label = { Text(prompt) }, enabled = !busy)
                }
            }
            Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(draft, { draft = it.take(240) }, Modifier.weight(1f), singleLine = true,
                    placeholder = { Text("Ask Mind AI") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }))
                TextButton(onClick = { send() }, enabled = !busy && draft.isNotBlank()) { Text("Send") }
            }
        }
    }
}

@Composable
internal fun MindScreen(vm: GalleryMindViewModel, back: () -> Unit, scan: (Long) -> Unit, review: () -> Unit, tasks: () -> Unit) {
    val session = androidx.lifecycle.viewmodel.compose.viewModel<MindSession>()
    session.Content(vm, back, scan, review, tasks)
}

@Composable
internal fun ReviewScreen(vm: GalleryMindViewModel, back: () -> Unit, scan: (Long) -> Unit) {
    val scans by vm.analyses.collectAsStateWithLifecycle()
    val media by vm.allMedia.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("All") }
    val results by produceState<List<ScreenshotAnalysisEntity>?>(null, scans, media, filter) {
        value = null
        value = withContext(Dispatchers.Default) {
            val active = media.mapTo(hashSetOf()) { it.id }
            scans.filter { it.hasSensitiveInfo && it.mediaId in active &&
                (filter == "All" || filter in it.sensitiveTypes.split(", ")) }
        }
    }
    Panel {
        Heading("Privacy review", back)
        Text("Only scanned photos appear here. Rescan older items to check for faces and contact details.")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Face", "Email", "Phone", "Password", "OTP").forEach { type ->
                FilterChip(filter == type, { filter = type }, { Text(type) })
            }
        }
        val rows = results
        if (rows == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (rows.isEmpty()) Text("No matches in this category.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.mediaId }) { row ->
                Card(onClick = { scan(row.mediaId) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(row.sensitiveTypes, style = MaterialTheme.typography.titleMedium)
                        Text("Scanned " + DateFormat.getDateInstance().format(java.util.Date(row.analysedAt)))
                    }
                }
            }
        }
    }
}
