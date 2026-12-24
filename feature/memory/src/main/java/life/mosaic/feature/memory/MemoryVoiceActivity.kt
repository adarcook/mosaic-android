package life.mosaic.feature.memory

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import life.mosaic.core.database.MemoryEntity
import life.mosaic.core.database.MemoryTranscriptEntity
import life.mosaic.core.database.memory.MemoryJournal

class MemoryVoiceActivity : ComponentActivity() {
    private lateinit var journal: MemoryJournal
    private lateinit var voice: MemoryVoice
    private lateinit var diagnostics: VoiceDiagnostics
    internal var diagnosticsEnabled by mutableStateOf(false)
        private set
    internal val diagnosticsAvailable get() = diagnostics.available
    private var operation: Job? = null
    private var expiration: Job? = null
    internal var transcript by mutableStateOf("")
        private set
    internal var answer by mutableStateOf("")
        private set
    internal var status by mutableStateOf("מוכן להקלטה")
        private set
    internal var timings by mutableStateOf<Map<String, Long>>(emptyMap())
        private set
    internal var busy by mutableStateOf(false)
        private set
    internal var recording by mutableStateOf(false)
        private set
    internal val isConversation: Boolean get() = conversationTurn
    internal var temporaryMode by mutableStateOf(false)
    internal var canStore by mutableStateOf(false)
        private set
    internal var memories by mutableStateOf<List<MemoryEntity>>(emptyList())
        private set
    internal var sources by mutableStateOf<List<MemoryTranscriptEntity>>(emptyList())
        private set
    private var transcriptId: String? = null
    private var pendingConversation = false
    private var conversationTurn = false
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) record(pendingConversation) else status = "נדרשת הרשאת מיקרופון כדי להקליט"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        journal = MemoryJournal(this)
        voice = MemoryVoice(this)
        diagnostics = VoiceDiagnostics(this)
        setContent { MaterialTheme { MemoryScreen(this) } }
        runOperation("פותח את הזיכרון המקומי") {
            refresh()
            status = "מוכן להקלטה"
        }
    }

    internal fun startVoice() = requestRecording(false)

    internal fun startConversation() = requestRecording(true)

    internal fun setDiagnostics(value: Boolean) {
        if (busy || !diagnostics.available) return
        try {
            diagnostics.enable(value)
            diagnosticsEnabled = value
        } catch (error: Exception) {
            status = "Diagnostic journal unavailable: ${error.javaClass.simpleName}"
        }
    }

    private fun voicePhase(stage: String, output: Bundle) {
        status = output.getString("text", status)
        diagnostics.event(stage, output.getString("ipc_event", "phase"), output)
    }

    private fun requestRecording(conversation: Boolean) {
        if (busy) return
        pendingConversation = conversation
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record(conversation)
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun record(conversation: Boolean) {
        val temporary = temporaryMode
        val test = conversation && diagnosticsEnabled
        runOperation("פותח מיקרופון") {
            expiration?.cancel()
            conversationTurn = conversation
            if (test) diagnostics.begin()
            transcript = ""
            answer = ""
            transcriptId = null
            canStore = false
            timings = emptyMap()
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val capturedAt = System.currentTimeMillis()
            val pcm = timed("הקלטה", "capture") {
                voice.record {
                    recording = true
                    status = "מקשיב · אפשר לדבר"
                }
            }
            recording = false
            status = "מתמלל במכשיר"
            val asr = try {
                diagnostics.event("capture", "pcm_metadata", Bundle().apply {
                    putInt("bytes", pcm.size)
                    putInt("sample_rate", 16_000)
                })
                timed("תמלול", "asr") { voice.transcribe(pcm, test) { voicePhase("asr", it) } }
            } finally {
                pcm.fill(0)
            }
            transcript = asr.getString("transcript").orEmpty()
            check(transcript.any { it.isLetterOrDigit() })
            report("asr_worker", asr, "verify_ms", "load_ms", "compute_ms")
            if (conversation) {
                status = "מכין תשובה מקומית עם Gemma"
                val gemma = timed("Gemma", "gemma") { voice.respond(transcript, test) { voicePhase("gemma", it) } }
                report("gemma_worker", gemma, "verify_ms", "load_ms", "generate_ms", "conversation_cleanup_ms")
                answer = gemma.getString("answer").orEmpty()
                status = "מכין הקראה מקומית"
                val speech = timed("הקראה", "tts") { voice.speak(answer, test) { voicePhase("tts", it) } }
                report("blue_worker", speech, "verify_ms", "load_ms", "synthesis_ms", "playback_ms", "playback_head_frames")
                diagnostics.event("turn", "complete")
                status = "ההקראה הסתיימה · השיחה לא נשמרה"
                return@runOperation
            }
            if (temporary) {
                expiration = lifecycleScope.launch {
                    delay(TEMPORARY_MILLIS)
                    transcript = ""
                    answer = ""
                    status = "התמלול הזמני פג"
                }
            } else {
                status = "שומר את התמלול במכשיר"
                val source = "voice:zipformer:" + asr.getString("model_revision", "unknown")
                transcriptId = timed("שמירת תמלול", "archive") {
                    journal.captureTranscript(transcript, source, capturedAt)
                }
                canStore = true
                refresh()
            }
            status = if (temporary) "תמלול זמני · עד סגירת המסך או 15 דקות"
                else "התמלול נשמר · בחרו מה לעשות איתו"
        }
    }

    internal fun endOrCancel() {
        if (recording) voice.finishPhrase() else operation?.cancel()
    }

    internal fun store(text: String, candidate: Boolean = false) {
        val id = transcriptId ?: return
        runOperation("שומר זיכרון") {
            timed("שמירת זיכרון", "store") { journal.store(id, text, candidate) }
            canStore = false
            refresh()
            status = if (candidate) "נשמר כמועמד לאישור" else "הזיכרון נשמר"
        }
    }

    internal fun update(memory: MemoryEntity, text: String, useCurrentTranscript: Boolean) {
        val source = if (useCurrentTranscript) transcriptId ?: return else null
        runOperation("שומר גרסה חדשה") {
            timed("תיקון", "update") { journal.revise(memory.id, text, source) }
            if (source != null) canStore = false
            refresh()
            status = "התיקון נשמר כגרסה חדשה"
        }
    }

    internal fun discard(id: String? = transcriptId) {
        runOperation("מוחק תמלול") {
            if (id != null && !journal.discard(id)) {
                status = "התמלול משמש מקור לזיכרון או לגרסה קודמת"
                return@runOperation
            }
            if (id == transcriptId) {
                expiration?.cancel()
                transcriptId = null
                transcript = ""
                answer = ""
                canStore = false
            }
            refresh()
            status = "התמלול נמחק"
        }
    }

    internal fun forget(memory: MemoryEntity) {
        runOperation("מוחק זיכרון") {
            journal.forget(memory.id)
            answer = ""
            refresh()
            status = "הזיכרון וגרסאותיו נמחקו"
        }
    }

    internal fun useAsQuery() {
        if (conversationTurn) return
        val query = transcript
        if (query.isBlank()) return
        runOperation("מחפש בזיכרון") {
            val result = timed("שליפה", "retrieve") { journal.retrieve(query) }
            answer = when (result.size) {
                0 -> "לא מצאתי זיכרון מאושר שמתאים לשאלה."
                1 -> result.single().content
                else -> "מצאתי כמה זיכרונות מתאימים. אפשר לעיין בהם במסך הזיכרונות."
            }
            status = "מכין תשובה קולית בעברית"
            val speech = timed("הקראה", "tts") { voice.speak(answer) { status = it.getString("text", status) } }
            report("blue_worker", speech, "verify_ms", "load_ms", "synthesis_ms", "playback_ms", "playback_head_frames")
            status = "ההקראה הסתיימה"
        }
    }

    internal fun setupVoice() {
        if (!busy) startActivity(Intent().setComponent(ComponentName(packageName, "life.mosaic.tensorllm.TtsSetupActivity")))
    }

    private suspend fun refresh() {
        memories = journal.memories()
        sources = journal.transcripts()
    }

    private fun runOperation(message: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = message
        operation = lifecycleScope.launch {
            try {
                action()
            } catch (_: TimeoutCancellationException) {
                runCatching { diagnostics.event("turn", "timeout") }
                status = "המנוע המקומי לא השלים את הפעולה בזמן"
            } catch (cancelled: CancellationException) {
                runCatching { diagnostics.event("turn", "cancelled") }
                status = "הפעולה הופסקה"
                throw cancelled
            } catch (error: Exception) {
                runCatching { diagnostics.event("turn", "error", Bundle().apply {
                    putString("error", error.stackTraceToString())
                }) }
                Log.i(TAG, "state=error kind=" + error.javaClass.simpleName)
                status = "הפעולה נכשלה · בדקו הרשאת מיקרופון והתקנת מנועי הקול"
            } finally {
                diagnostics.finish()
                recording = false
                busy = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    private suspend fun <T> timed(label: String, stage: String, action: suspend () -> T): T {
        val start = SystemClock.elapsedRealtime()
        diagnostics.event(stage, "start")
        val result = action()
        val duration = SystemClock.elapsedRealtime() - start
        diagnostics.event(stage, "end", Bundle().apply { putLong("duration_ms", duration) })
        timings = timings + (label to duration)
        Log.i(TAG, "stage=$stage elapsed_ms=$duration")
        return result
    }

    private fun report(stage: String, output: Bundle, vararg fields: String) {
        val numbers = fields.filter(output::containsKey).map { key -> "$key=${output.getLong(key)}" }
        Log.i(TAG, "stage=$stage " + numbers.joinToString(" "))
    }

    override fun onStop() {
        operation?.cancel()
        diagnostics.stop()
        diagnosticsEnabled = false
        if (conversationTurn || expiration?.isActive == true) {
            expiration?.cancel()
            transcript = ""
            answer = ""
        }
        super.onStop()
    }

    private companion object {
        const val TAG = "MosaicMemory"
        const val TEMPORARY_MILLIS = 15 * 60 * 1000L
    }
}
