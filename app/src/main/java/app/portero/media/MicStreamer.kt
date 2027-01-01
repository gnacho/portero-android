package app.portero.media

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import kotlin.concurrent.thread

/**
 * Captures the microphone at 8 kHz mono, converts to G.711 µ-law and hands the
 * bytes to an OkHttp request body that streams them to /api/talk.
 */
class MicStreamer {

    private var recorder: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var worker: Thread? = null

    @Volatile
    private var running = false

    val isRunning: Boolean get() = running

    /** One per talk: a request still ending must not take the audio of the next one. */
    private var frames = FrameQueue()

    fun start(): Boolean {
        if (running) return true
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return false
        val size = maxOf(minBuffer, SAMPLE_RATE)
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                size * 2,
            )
        } catch (e: SecurityException) {
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }

        if (AcousticEchoCanceler.isAvailable()) {
            aec = AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true }
        }

        android.util.Log.i("MicStreamer", "start: source=VOICE_COMMUNICATION rate=$SAMPLE_RATE buffer=$size")
        recorder = record
        running = true
        val queue = FrameQueue()
        frames = queue
        record.startRecording()
        worker = thread(name = "mic-streamer") {
            val buffer = ByteArray(320) // 20 ms at 8 kHz, 16 bit
            while (running) {
                val read = record.read(buffer, 0, buffer.size)
                if (read > 0) {
                    val ulaw = Ulaw.encode(buffer, read)
                    queue.add(ulaw)
                }
            }
        }
        return true
    }

    fun stop() {
        if (!running) return
        android.util.Log.i("MicStreamer", "stop")
        running = false
        worker?.join(500)
        worker = null
        recorder?.let {
            runCatching { it.stop() }
            it.release()
        }
        recorder = null
        aec?.release()
        aec = null
        frames.end()
    }

    fun body(): RequestBody = body(frames)

    private fun body(queue: FrameQueue): RequestBody = object : RequestBody() {
        override fun contentType() = "audio/basic".toMediaType()

        // A live microphone stream can not be replayed: tell OkHttp so it does
        // not try to retry the request with an empty queue.
        override fun isOneShot(): Boolean = true

        override fun writeTo(sink: BufferedSink) {
            while (true) {
                val frame = queue.next() ?: break
                sink.write(frame)
                sink.flush()
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 8000
    }
}
