package life.mosaic.feature.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import life.mosaic.core.database.MemoryEntity
import java.text.DateFormat
import java.util.Date

@Composable
internal fun MemoryScreen(activity: MemoryVoiceActivity) {
    var showReview by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var selectCorrection by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Edit?>(null) }
    var delete by remember { mutableStateOf<MemoryEntity?>(null) }
    var expandedSource by remember { mutableStateOf<String?>(null) }
    val byId = activity.sources.associateBy { it.id }
    val current = activity.memories.filter { it.status != "superseded" }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        LazyColumn(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("Mosaic · זיכרון אישי", Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.headlineSmall)
            }
            item {
                Button(onClick = activity::startConversation, enabled = !activity.busy, modifier = Modifier.fillMaxWidth()) {
                    Text("שיחה קולית · ללא שמירה")
                }
                if (activity.diagnosticsAvailable) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Switch(activity.diagnosticsEnabled, activity::setDiagnostics, enabled = !activity.busy)
                        Text("לוגים מלאים לבדיקה בלבד (ללא מידע אישי)")
                    }
                    if (activity.diagnosticsEnabled) Text("התמלול, התשובה והקול שנוצר נשמרים זמנית במכשיר. לא מוקלט שמע מהמיקרופון לקובץ. השתמש רק בשאלות בדיקה.", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(activity.temporaryMode, { activity.temporaryMode = it }, enabled = !activity.busy)
                    Text(if (activity.temporaryMode) "תמלול זמני · עד 15 דקות"
                        else "התמלולים נשמרים במכשיר")
                }
                Button(onClick = {
                    if (activity.busy) activity.endOrCancel() else activity.startVoice()
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(when {
                        activity.recording -> "סיום הקלטה"
                        activity.busy -> "עצירה"
                        else -> "התחלת בדיקה קולית"
                    })
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(activity.status, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        for ((stage, millis) in activity.timings) Text("$stage · $millis ms",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (activity.transcript.isNotEmpty()) item {
                Text("תמלול", style = MaterialTheme.typography.titleMedium)
                Text(activity.transcript)
                if (!activity.isConversation) TextButton(onClick = activity::useAsQuery, enabled = !activity.busy) {
                    Text("שליפה והקראה")
                }
                if (activity.canStore) {
                    TextButton(onClick = { edit = Edit(activity.transcript) }, enabled = !activity.busy) {
                        Text("שמירה בזיכרון")
                    }
                    if (current.isNotEmpty()) {
                        TextButton(onClick = { selectCorrection = true }, enabled = !activity.busy) {
                            Text("תיקון זיכרון קיים")
                        }
                    }
                }
                TextButton(onClick = { activity.discard() }, enabled = !activity.busy) {
                    Text("השלכת תמלול")
                }
            }
            if (activity.answer.isNotEmpty()) item {
                Text("תשובה", style = MaterialTheme.typography.titleMedium)
                Text(activity.answer)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showReview = !showReview }) {
                        Text(if (showReview) "סגירת זיכרונות" else "עיון בזיכרונות")
                    }
                    TextButton(onClick = activity::setupVoice, enabled = !activity.busy) { Text("הגדרת קול") }
                }
            }
            if (showReview) {
                item {
                    TextButton(onClick = { showHistory = !showHistory }) {
                        Text(if (showHistory) "הצגת זיכרונות נוכחיים" else "הצגת גרסאות קודמות")
                    }
                }
                items(if (showHistory) activity.memories else current, key = { it.id }) { memory ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(memory.content)
                            val label = when (memory.status) {
                                "active" -> "מאושר"
                                "candidate" -> "מועמד לאישור"
                                else -> "גרסה קודמת"
                            }
                            Text("$label · ${date(memory.updatedAtEpochMillis)}")
                            byId[memory.transcriptId]?.let { Text("מקור: ${it.text}") }
                            if (memory.status != "superseded") {
                                TextButton(onClick = { edit = Edit(memory.content, memory) }, enabled = !activity.busy) {
                                    Text(if (memory.status == "candidate") "בדיקה ואישור" else "תיקון")
                                }
                                TextButton(onClick = { delete = memory }, enabled = !activity.busy) {
                                    Text("מחיקת זיכרון")
                                }
                            }
                        }
                    }
                }
                item { Text("תמלולים · ${activity.sources.count { it.source != "user_edit" }}") }
                items(activity.sources.filter { it.source != "user_edit" }, key = { it.id }) { source ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(if (expandedSource == source.id) source.text else source.text.take(120))
                            Text(date(source.capturedAtEpochMillis), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { expandedSource = if (expandedSource == source.id) null else source.id }) {
                                Text(if (expandedSource == source.id) "צמצום" else "הצגת תמלול מלא")
                            }
                            if (activity.memories.none { it.transcriptId == source.id }) {
                                TextButton(onClick = { activity.discard(source.id) }, enabled = !activity.busy) {
                                    Text("מחיקת תמלול")
                                }
                            }
                        }
                    }
                }
            }
            item { Column(Modifier.padding(bottom = 12.dp)) {} }
        }
        if (selectCorrection) {
            AlertDialog(onDismissRequest = { selectCorrection = false }, title = { Text("איזה זיכרון לתקן?") },
                text = {
                    LazyColumn {
                        items(current, key = { it.id }) { memory ->
                            TextButton(onClick = {
                                edit = Edit(activity.transcript, memory, true)
                                selectCorrection = false
                            }) { Text(memory.content) }
                        }
                    }
                }, confirmButton = { TextButton(onClick = { selectCorrection = false }) { Text("ביטול") } })
        }
        edit?.let { pending ->
            var text by remember(pending) { mutableStateOf(pending.text) }
            var candidate by remember(pending) { mutableStateOf(false) }
            val memory = pending.memory
            AlertDialog(onDismissRequest = { edit = null },
                title = { Text(if (memory == null) "שמירה בזיכרון" else "גרסה חדשה") },
                text = {
                    Column {
                        if (memory != null) Text(memory.content, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(text, { text = it }, minLines = 2, label = { Text("תוכן הזיכרון") })
                        if (memory == null) Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Switch(candidate, { candidate = it })
                            Text("מועמד לאישור")
                        }
                    }
                },
                confirmButton = {
                    TextButton(enabled = text.isNotBlank() && !activity.busy, onClick = {
                        if (memory == null) activity.store(text, candidate)
                        else activity.update(memory, text, pending.fromVoice)
                        edit = null
                    }) { Text("אישור") }
                },
                dismissButton = { TextButton(onClick = { edit = null }) { Text("ביטול") } })
        }
        delete?.let { memory ->
            AlertDialog(onDismissRequest = { delete = null }, title = { Text("מחיקת הזיכרון וגרסאותיו") },
                text = { Text("אפשר למחוק גם את תמלולי המקור מרשימת התמלולים.") },
                confirmButton = {
                    TextButton(onClick = { activity.forget(memory); delete = null }) { Text("מחיקה") }
                },
                dismissButton = { TextButton(onClick = { delete = null }) { Text("ביטול") } })
        }
    }
}

private data class Edit(val text: String, val memory: MemoryEntity? = null, val fromVoice: Boolean = false)

private fun date(epochMillis: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    .format(Date(epochMillis))
