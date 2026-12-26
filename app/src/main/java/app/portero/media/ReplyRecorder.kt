package app.portero.media

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

/**
 * Hold-to-record for a quick reply (#60): the microphone at 8 kHz mono, as
 * [MicStreamer] captures it, kept in memory and capped at [MAX_MS].
 */
class ReplyRecorder {
    private var recorder: AudioRecord? = null
    private var worker: Thread? = null
    private val pcm = ByteArrayOutputStream()

    @Volatile
    private var running = false

    val recording: Boolean get() = running

    fun start(): Boolean {
        if (running) return true
        val rate = ReplyAudio.RATE
        val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return false
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, rate) * 2,
            )
        } catch (e: SecurityException) {
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }
        pcm.reset()
        recorder = record
        running = true
        record.startRecording()
        val limit = rate * 2 * MAX_MS / 1000
        worker = thread(name = "reply-recorder") {
            val buffer = ByteArray(320)
            while (running && pcm.size() < limit) {
                val read = record.read(buffer, 0, buffer.size)
                if (read > 0) pcm.write(buffer, 0, minOf(read, limit - pcm.size()))
            }
        }
        return true
    }

    /** The µ-law clip, or null when nothing worth keeping was recorded. */
    fun stop(): ByteArray? {
        if (recorder == null) return null
        running = false
        worker?.join(500)
        worker = null
        recorder?.let {
            runCatching { it.stop() }
            it.release()
        }
        recorder = null
        val bytes = pcm.toByteArray()
        pcm.reset()
        Log.i("ReplyRecorder", "recorded ${bytes.size / 2} samples")
        if (bytes.size / 2 < ReplyAudio.RATE * MIN_MS / 1000) return null
        return Ulaw.encode(bytes, bytes.size)
    }

    companion object {
        const val MAX_MS = 6_000
        const val MIN_MS = 300
    }
}

/** Plays a µ-law clip on this phone, so the user hears what the door will say. */
object ReplyPreview {
    private var track: AudioTrack? = null

    @Synchronized
    fun play(ulaw: ByteArray) {
        stop()
        val samples = ReplyAudio.decode(ulaw)
        if (samples.isEmpty()) return
        val audio = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(ReplyAudio.RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * 2)
            .build()
        audio.write(samples, 0, samples.size)
        audio.play()
        track = audio
    }

    @Synchronized
    fun stop() {
        track?.let {
            runCatching { it.stop() }
            it.release()
        }
        track = null
    }
}
