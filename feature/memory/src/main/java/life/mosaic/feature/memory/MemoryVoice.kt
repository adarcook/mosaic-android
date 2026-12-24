package life.mosaic.feature.memory

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class MemoryVoice(private val context: Context) {
    @Volatile private var finishRecording = false

    fun finishPhrase() {
        finishRecording = true
    }

    // The microphone is open only for a user-initiated, bounded foreground turn.
    suspend fun record(onReady: () -> Unit): ByteArray = withContext(Dispatchers.IO) {
        finishRecording = false
        val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT)
        check(minimum > 0)
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum * 2, 8192))
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            withContext(Dispatchers.Main) { onReady() }
            val samples = ShortArray(1024)
            val pcm = ByteBuffer.allocate(RATE * MAX_SECONDS * 2).order(ByteOrder.LITTLE_ENDIAN)
            while (!finishRecording && pcm.remaining() >= 2) {
                val count = recorder.read(samples, 0, minOf(samples.size, pcm.remaining() / 2),
                    AudioRecord.READ_NON_BLOCKING)
                check(count >= 0)
                if (count == 0) delay(20)
                for (index in 0 until count) pcm.putShort(samples[index])
            }
            pcm.array().copyOf(pcm.position()).also { check(it.size >= RATE) }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }

    suspend fun transcribe(pcm: ByteArray, diagnostics: Boolean = false, phase: (Bundle) -> Unit): Bundle {
        val output = call(ComponentName("life.mosaic.zipformergate",
            "life.mosaic.zipformergate.ZipformerVoiceService"), 40_000,
            Bundle().apply { putByteArray("pcm16", pcm); putBoolean("voice_diagnostics", diagnostics) }, phase)
        check(output.getString("asr_engine") == "zipformer")
        return output
    }

    suspend fun respond(text: String, diagnostics: Boolean = false, phase: (Bundle) -> Unit): Bundle {
        require(text.any { it.isLetterOrDigit() })
        val output = call(ComponentName(context.packageName, "life.mosaic.tensorllm.GemmaService"),
            240_000, Bundle().apply {
                putString("text", text)
                putBoolean("local_voice", true)
                putBoolean("voice_diagnostics", diagnostics)
                putString("foreground_session", UUID.randomUUID().toString())
            }, phase)
        check(output.getString("backend") == "NPU")
        check(!output.getString("answer").isNullOrBlank())
        return output
    }

    suspend fun speak(text: String, diagnostics: Boolean = false, phase: (Bundle) -> Unit): Bundle {
        val output = call(ComponentName(context.packageName, "life.mosaic.tensorllm.TtsService"),
            120_000, Bundle().apply {
                putString("answer", text)
                putBoolean("local_memory", true)
                putBoolean("voice_diagnostics", diagnostics)
                putString("foreground_session", UUID.randomUUID().toString())
            }, phase)
        check(output.getDouble("audio_seconds") > 0 &&
            output.getLong("playback_head_frames") > 0)
        return output
    }

    // Observe worker death before loading the next worker. Unbind alone is
    // asynchronous, and cancellation must also terminate native inference.
    private suspend fun call(
        component: ComponentName,
        timeout: Long,
        request: Bundle,
        phase: (Bundle) -> Unit,
    ): Bundle = withContext(Dispatchers.Main) {
        val result = CompletableDeferred<Bundle>()
        val released = CompletableDeferred<Unit>()
        var binder: IBinder? = null
        var bound = false
        val death = IBinder.DeathRecipient {
            released.complete(Unit)
            result.completeExceptionally(IOException("Local voice worker exited"))
        }
        val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (!result.isCompleted) when (message.what) {
                2 -> try { phase(message.data) } catch (error: Exception) {
                    result.completeExceptionally(error)
                }
                4, 5 -> {
                    if (request.getBoolean("voice_diagnostics")) {
                        val details = Bundle(message.data).apply {
                            putString("ipc_event", if (message.what == 4) "result" else "error")
                        }
                        try { phase(details) } catch (error: Exception) {
                            result.completeExceptionally(error)
                        }
                    }
                    if (message.what == 4) result.complete(message.data)
                    else result.completeExceptionally(IOException("Local voice worker failed"))
                }
            }
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, remote: IBinder) {
                binder = remote
                try {
                    remote.linkToDeath(death, 0)
                    Messenger(remote).send(Message.obtain(null, 1).apply {
                        replyTo = reply
                        data = request
                    })
                } catch (_: android.os.RemoteException) {
                    result.completeExceptionally(IOException("Local voice worker unavailable"))
                    if (!remote.isBinderAlive) released.complete(Unit)
                }
            }
            override fun onServiceDisconnected(name: ComponentName) {
                result.completeExceptionally(IOException("Local voice worker disconnected"))
            }
            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
            override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
        }
        try {
            bound = context.bindService(Intent().setComponent(component), connection, Context.BIND_AUTO_CREATE)
            check(bound) { "Local voice worker unavailable" }
            withTimeout(timeout) { result.await() }
        } finally {
            withContext(NonCancellable) {
                val remote = binder
                try {
                    if (remote != null && remote.isBinderAlive) {
                        runCatching { Messenger(remote).send(Message.obtain(null, 9)) }
                    }
                    if (bound) context.unbindService(connection)
                    if (remote != null) {
                        if (!remote.isBinderAlive) released.complete(Unit)
                        withTimeout(8_000) { released.await() }
                    }
                } finally {
                    if (remote != null) runCatching { remote.unlinkToDeath(death, 0) }
                }
            }
        }
    }

    private companion object {
        const val RATE = 16_000
        const val MAX_SECONDS = 12
    }
}
