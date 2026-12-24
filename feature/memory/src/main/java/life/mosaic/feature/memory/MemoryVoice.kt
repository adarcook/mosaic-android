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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

    suspend fun transcribe(pcm: ByteArray, phase: (Bundle) -> Unit): Bundle {
        val output = call(ComponentName("life.mosaic.zipformergate",
            "life.mosaic.zipformergate.ZipformerVoiceService"), 40_000,
            Bundle().apply { putByteArray("pcm16", pcm) }, phase)
        check(output.getString("asr_engine") == "zipformer")
        return output
    }

    suspend fun speak(text: String, phase: (Bundle) -> Unit): Bundle {
        val output = call(ComponentName(context.packageName, "life.mosaic.tensorllm.TtsService"),
            120_000, Bundle().apply {
                putString("answer", text)
                putBoolean("local_memory", true)
                putString("foreground_session", UUID.randomUUID().toString())
            }, phase)
        check(output.getDouble("audio_seconds") > 0 &&
            output.getLong("playback_head_frames") > 0)
        return output
    }

    private suspend fun call(
        component: ComponentName,
        timeout: Long,
        request: Bundle,
        phase: (Bundle) -> Unit,
    ): Bundle = withTimeout(timeout) {
        suspendCancellableCoroutine { continuation ->
            val main = Handler(Looper.getMainLooper())
            lateinit var connection: ServiceConnection
            var bound = false
            fun unbind() {
                if (!bound) return
                bound = false
                context.unbindService(connection)
            }
            fun finish(data: Bundle? = null) {
                if (!continuation.isActive) return
                unbind()
                if (data != null) continuation.resume(data)
                else continuation.resumeWithException(IOException("Local voice worker unavailable"))
            }
            val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
                if (continuation.isActive) {
                    when (message.what) {
                        2 -> phase(message.data)
                        4 -> finish(message.data)
                        5 -> finish()
                    }
                }
                true
            })
            connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    if (!continuation.isActive) return
                    try {
                        Messenger(binder).send(Message.obtain(null, 1).apply {
                            replyTo = reply
                            data = request
                        })
                    } catch (_: android.os.RemoteException) {
                        finish()
                    }
                }
                override fun onServiceDisconnected(name: ComponentName) = finish()
                override fun onBindingDied(name: ComponentName) = finish()
                override fun onNullBinding(name: ComponentName) = finish()
            }
            continuation.invokeOnCancellation { main.post { unbind() } }
            try {
                bound = context.bindService(Intent().setComponent(component), connection, Context.BIND_AUTO_CREATE)
                if (!bound) finish()
            } catch (_: SecurityException) {
                finish()
            }
        }
    }

    private companion object {
        const val RATE = 16_000
        const val MAX_SECONDS = 12
    }
}
