package life.mosaic.tensorllm

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import life.mosaic.core.database.memory.MemoryJournal
import life.mosaic.feature.memory.MemoryVoice
import life.mosaic.feature.memory.VoiceDiagnostics
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Runs against the installed, model-provisioned Pixel. Run phases in order, in
 * separate instrumentation invocations, so Room and both workers start fresh.
 * Fixtures are synthetic Hebrew rendered by the already-installed BlueTTS pack.
 */
class MemoryAcceptance : Instrumentation() {
    private lateinit var phase: String

    override fun onCreate(arguments: Bundle) {
        super.onCreate(arguments)
        phase = arguments.getString("phase").orEmpty()
        start()
    }

    override fun onStart() {
        val report = Bundle()
        try {
            runBlocking {
                val journal = MemoryJournal(targetContext)
                val voice = MemoryVoice(targetContext)
                when (phase) {
                    "store" -> {
                        val text = transcribe(voice, "צבע העפיפון של פרח הירח הוא ירוק.", "ירוק", report)
                        val source = archive(journal, text, report)
                        measured(report, "store_ms") { journal.store(source, text) }
                        check(journal.retrieve("צבע העפיפון של פרח הירח").single().content == text)
                    }
                    "update" -> {
                        val original = journal.retrieve("צבע העפיפון של פרח הירח").single()
                        check(original.content.contains("ירוק"))
                        val text = transcribe(voice, "צבע העפיפון של פרח הירח הוא אדום.", "אדום", report)
                        val source = archive(journal, text, report)
                        measured(report, "update_ms") { journal.revise(original.id, text, source) }
                        val current = journal.retrieve("צבע העפיפון של פרח הירח").single()
                        check(current.supersedesId == original.id && current.transcriptId != original.transcriptId)
                        check(journal.memories().any { it.id == original.id && it.status == "superseded" })
                    }
                    "retrieve" -> {
                        val query = transcribe(voice, "מה צבע העפיפון של פרח הירח?", "צבע", report)
                        val source = archive(journal, query, report)
                        val memory = measured(report, "retrieve_ms") { journal.retrieve(query).single() }
                        check(memory.content.contains("אדום") && !memory.content.contains("ירוק"))
                        check(journal.transcripts().any { it.id == memory.transcriptId && it.processingStatus == "update" })
                        val metrics = measured(report, "tts_ms") {
                            withContext(Dispatchers.Main) { voice.speak(memory.content) {} }
                        }
                        copyMetrics(report, "tts", metrics, "verify_ms", "load_ms", "synthesis_ms",
                            "playback_ms", "playback_head_frames")
                        check(journal.discard(source))
                        val previous = journal.memories().single { it.id == memory.supersedesId }
                        journal.forget(memory.id)
                        check(journal.discard(memory.transcriptId))
                        check(journal.discard(previous.transcriptId))
                    }
                    "voice_components" -> {
                        // Synthetic input is a component/integration probe only.
                        // Real microphone and listener acceptance remain manual.
                        val before = File(targetContext.filesDir, "llm-sessions").list()?.toSet().orEmpty()
                        val transcriptsBefore = journal.transcripts().size
                        check(runCatching { voice.respond("") {} }.exceptionOrNull() is IllegalArgumentException)
                        repeat(2) { turn ->
                            val timings = Bundle()
                            val request = transcribe(voice, "מה הצבע של השמיים ביום בהיר?", "שמיים", timings)
                            val response = measured(timings, "gemma_ms") { voice.respond(request) {} }
                            check(response.getString("backend") == "NPU")
                            check(response.getString("answer").orEmpty().isNotBlank())
                            copyMetrics(timings, "gemma", response, "verify_ms", "load_ms", "generate_ms")
                            val speech = measured(timings, "tts_ms") { voice.speak(response.getString("answer").orEmpty()) {} }
                            copyMetrics(timings, "tts", speech, "verify_ms", "load_ms", "synthesis_ms", "playback_ms",
                                "playback_head_frames")
                            for (key in timings.keySet()) report.putLong("turn_${turn + 1}_$key", timings.getLong(key))
                        }
                        check(File(targetContext.filesDir, "llm-sessions").list()?.toSet().orEmpty() == before)
                        check(journal.transcripts().size == transcriptsBefore)
                    }
                    "voice_diagnostics" -> {
                        val diagnostics = VoiceDiagnostics(targetContext)
                        val file = File(targetContext.cacheDir, "voice-diagnostics.jsonl")
                        val wave = File(targetContext.cacheDir, "voice-diagnostic-generated.wav")
                        check(!diagnostics.enabled)
                        val previous = if (file.exists()) file.readText() else null
                        val previousWave = if (wave.exists()) wave.readBytes() else null
                        diagnostics.begin()
                        diagnostics.event("disabled", "fixture")
                        check((if (file.exists()) file.readText() else null) == previous)
                        check(if (previousWave == null) !wave.exists() else wave.readBytes().contentEquals(previousWave))
                        diagnostics.enable(true)
                        try {
                            diagnostics.begin()
                            diagnostics.event("capture", "fixture", Bundle().apply {
                                putByteArray("pcm16", byteArrayOf(1, 2, 3))
                            })
                            val request = transcribe(voice, "מה הצבע של השמיים ביום בהיר", "שמיים", report, true) {
                                diagnostics.event("asr", it.getString("ipc_event", "phase"), it)
                            }
                            val reply = voice.respond(request, true) {
                                diagnostics.event("gemma", it.getString("ipc_event", "phase"), it)
                            }
                            voice.speak(reply.getString("answer").orEmpty(), true) {
                                diagnostics.event("tts", it.getString("ipc_event", "phase"), it)
                            }
                            diagnostics.event("turn", "complete")
                            diagnostics.finish()
                            val entries = file.readLines().map { org.json.JSONObject(it) }
                            check(entries.map { it.getString("turn_id") }.distinct().size == 1)
                            val fields = entries.map { it.getJSONObject("details") }
                            check(fields.none { it.has("pcm16") })
                            check(fields.any { it.optString("transcript") == request })
                            check(fields.any { it.optString("prompt") == request && it.has("system_prompt") })
                            check(fields.any { it.optString("answer") == reply.getString("answer") })
                            check(fields.any { it.optString("normalized_text").isNotBlank() })
                            check(fields.any { it.optString("chunk_text").isNotBlank() })
                            check(fields.any { it.optString("phonemes").isNotBlank() })
                            check(fields.any { it.optLong("playback_head_frames") > 0 })
                            val exported = fields.filter { it.has("wav_frames") }
                            check(exported.isNotEmpty())
                            var frames = 0
                            for (chunk in exported) {
                                check(chunk.getInt("wav_start_frame") == frames)
                                frames += chunk.getInt("wav_frames")
                            }
                            val header = ByteBuffer.wrap(wave.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
                            check(header.getInt(24) == exported.first().getInt("sample_rate"))
                            check(header.getInt(40) == frames * 2 && wave.length() == 44L + frames * 2)
                            report.putInt("generated_wave_frames", frames)
                            val lines = entries.size
                            diagnostics.begin()
                            check(!wave.exists())
                            diagnostics.event("turn", "second_fixture")
                            diagnostics.finish()
                            check(file.readLines().size > lines)
                            report.putInt("diagnostic_events", lines)
                        } finally {
                            diagnostics.enable(false)
                            check(!file.exists() && !wave.exists())
                        }
                    }
                    "gate" -> {
                        val token = "ניסיון מועמד ${SystemClock.elapsedRealtime()}"
                        val source = archive(journal, token, report)
                        journal.store(source, token, candidate = true)
                        val candidate = journal.memories().single { it.transcriptId == source }
                        check(candidate.status == "candidate")
                        check(journal.retrieve(token).none { it.transcriptId == source })
                        journal.forget(candidate.id)
                        check(journal.discard(source))
                        val temporary = archive(journal, "תמלול סינתטי למחיקה", report)
                        check(journal.discard(temporary))
                        check(journal.transcripts().none { it.id == temporary })
                    }
                    else -> error("Expected store, update, retrieve, gate, voice_components or voice_diagnostics")
                }
            }
            report.putString("result", "pass")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("result", "failed")
            report.putString("error", failure.stackTrace.take(5).joinToString("\n"))
            report.putString("error_type", failure.javaClass.simpleName)
            finish(Activity.RESULT_CANCELED, report)
        }
    }

    private suspend fun transcribe(voice: MemoryVoice, text: String, expected: String, report: Bundle,
                                   diagnostics: Boolean = false, phase: (Bundle) -> Unit = {}): String {
        val pcm = measured(report, "fixture_render_ms") {
            val model = BlueVoice(File(targetContext.getExternalFilesDir(null), "blue-voice"))
            try {
                model.resetNoise()
                val samples = model.synthesize(text) {}
                val count = samples.size.toLong().times(16_000).div(model.rate).toInt()
                val bytes = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (index in 0 until count) {
                    val at = index * (model.rate / 16_000.0)
                    val low = at.toInt()
                    val high = minOf(low + 1, samples.lastIndex)
                    val value = samples[low] + (samples[high] - samples[low]) * (at - low)
                    bytes.putShort((value.coerceIn(-1.0, 1.0) * 32767).roundToInt().toShort())
                }
                bytes.array()
            } finally {
                model.close()
            }
        }
        val result = try {
            measured(report, "asr_ms") { withContext(Dispatchers.Main) { voice.transcribe(pcm, diagnostics, phase) } }
        } finally {
            pcm.fill(0)
        }
        copyMetrics(report, "asr", result, "verify_ms", "load_ms", "compute_ms")
        val transcript = result.getString("transcript").orEmpty()
        check(transcript.contains(expected))
        return transcript
    }

    private suspend fun archive(journal: MemoryJournal, text: String, report: Bundle): String =
        measured(report, "archive_ms") { journal.captureTranscript(text, "qa:synthetic:zipformer", System.currentTimeMillis()) }

    private suspend fun <T> measured(report: Bundle, key: String, operation: suspend () -> T): T {
        val start = SystemClock.elapsedRealtime()
        return operation().also { report.putLong(key, SystemClock.elapsedRealtime() - start) }
    }

    private fun copyMetrics(report: Bundle, stage: String, metrics: Bundle, vararg keys: String) {
        keys.forEach { report.putLong("${stage}_$it", metrics.getLong(it)) }
    }
}
