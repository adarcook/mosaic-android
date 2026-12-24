package life.mosaic.feature.memory

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Explicit synthetic-test journal; never called by ordinary voice/memory turns. */
class VoiceDiagnostics(context: Context) {
    val available = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val file = File(context.cacheDir, "voice-diagnostics.jsonl")
    private val generatedWave = File(context.cacheDir, "voice-diagnostic-generated.wav")
    var enabled = false
        private set
    private var turn: String? = null

    fun enable(value: Boolean) {
        check(available)
        for (artifact in listOf(file, generatedWave)) clear(artifact)
        enabled = value
        turn = null
    }

    fun begin() {
        if (!enabled) return
        clear(generatedWave) // Only the latest opted-in turn has an output WAV.
        turn = UUID.randomUUID().toString()
        event("turn", "start")
    }

    private fun clear(artifact: File) {
        if (artifact.exists()) check(artifact.delete()) { "Could not clear diagnostic artifact" }
    }

    fun finish() { turn = null }
    fun stop() { enabled = false }

    fun event(stage: String, kind: String, details: Bundle = Bundle()) {
        val id = turn ?: return
        val fields = JSONObject()
        // Only scalar IPC fields: never PCM, audio, arrays or Parcelable data.
        for (key in details.keySet().sorted()) {
            when (val value = details.get(key)) {
                is String, is Number, is Boolean -> fields.put(key, value)
            }
        }
        val line = JSONObject().put("turn_id", id).put("elapsed_ms", SystemClock.elapsedRealtime())
            .put("at_ms", System.currentTimeMillis()).put("stage", stage).put("event", kind)
            .put("details", fields).toString() + "\n"
        // Never silently truncate a test session. Export before starting another.
        check(file.length() + line.toByteArray(Charsets.UTF_8).size <= 512 * 1024) {
            "Diagnostic journal full; export it and start a new session"
        }
        file.appendText(line, Charsets.UTF_8)
    }
}
