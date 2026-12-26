package app.portero.media

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mono or interleaved 16-bit samples at [rate] Hz. */
class Pcm(val samples: ShortArray, val rate: Int, val channels: Int = 1)

/**
 * Turns a quick reply (#60) into what the talk channel takes: G.711 µ-law,
 * 8 kHz, mono. Pure code, so the conversion is tested on the JVM.
 */
object ReplyAudio {

    const val RATE = MicStreamer.SAMPLE_RATE

    /** µ-law silence: the byte the encoder gives for a zero sample. */
    const val SILENCE: Byte = 0xFF.toByte()

    /** Silence after the clip, so the door does not cut its last syllable. */
    const val TAIL_MS = 300

    /**
     * Reads a RIFF/WAVE file of 16-bit PCM, the format TextToSpeech writes. A
     * data chunk whose size is unknown (0 or past the end, as some engines
     * leave it) runs to the end of the file.
     */
    fun parseWav(bytes: ByteArray): Pcm {
        if (bytes.size < 12 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE"
        ) {
            throw IOException("not a WAV file")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var format = -1
        var channels = 0
        var rate = 0
        var bits = 0
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val declared = buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL
            val start = pos + 8
            val available = (bytes.size - start).toLong()
            when (id) {
                "fmt " -> {
                    if (declared < 16 || available < 16) throw IOException("short fmt chunk")
                    format = buf.getShort(start).toInt() and 0xFFFF
                    channels = buf.getShort(start + 2).toInt() and 0xFFFF
                    rate = buf.getInt(start + 4)
                    bits = buf.getShort(start + 14).toInt() and 0xFFFF
                }
                "data" -> {
                    if (format != 1 && format != 0xFFFE) throw IOException("WAV format $format is not PCM")
                    if (bits != 16) throw IOException("WAV has $bits-bit samples, not 16")
                    if (channels < 1 || rate <= 0) throw IOException("WAV without channels or rate")
                    val size = if (declared == 0L || declared > available) available else declared
                    val count = (size / 2).toInt()
                    val samples = ShortArray(count) { buf.getShort(start + it * 2) }
                    return Pcm(samples, rate, channels)
                }
            }
            // Chunks are padded to an even size.
            pos = (start + declared + (declared and 1L)).coerceAtMost(bytes.size.toLong()).toInt()
        }
        throw IOException("WAV without data")
    }

    /** Averages the channels into one. */
    fun mono(pcm: Pcm): Pcm {
        if (pcm.channels == 1) return pcm
        val frames = pcm.samples.size / pcm.channels
        val out = ShortArray(frames) { f ->
            var sum = 0
            for (c in 0 until pcm.channels) sum += pcm.samples[f * pcm.channels + c]
            (sum / pcm.channels).toShort()
        }
        return Pcm(out, pcm.rate, 1)
    }

    /**
     * Linear resampling. Going down, each output sample is the mean of the
     * input it covers, which is a crude low-pass, enough for a voice that the
     * door plays at telephone quality.
     */
    fun resample(samples: ShortArray, from: Int, to: Int): ShortArray {
        require(from > 0 && to > 0)
        if (from == to || samples.isEmpty()) return samples.copyOf()
        val outCount = ((samples.size.toLong() * to + from - 1) / from).toInt()
        val step = from.toDouble() / to
        val last = samples.size - 1
        return ShortArray(outCount) { i ->
            val pos = i * step
            if (step > 1.0) {
                val first = pos.toInt().coerceAtMost(last)
                val end = (pos + step).toInt().coerceIn(first + 1, samples.size)
                var sum = 0L
                for (k in first until end) sum += samples[k]
                (sum / (end - first)).toInt().toShort()
            } else {
                val a = pos.toInt().coerceAtMost(last)
                val b = (a + 1).coerceAtMost(last)
                val frac = pos - a
                (samples[a] + (samples[b] - samples[a]) * frac).toInt().toShort()
            }
        }
    }

    fun encode(samples: ShortArray): ByteArray = ByteArray(samples.size) { Ulaw.encodeOne(samples[it]) }

    /** µ-law back to 16-bit PCM, for the local preview. */
    fun decodeOne(byte: Byte): Short {
        val u = (byte.toInt() xor 0xFF) and 0xFF
        val sign = u and 0x80
        val exponent = (u shr 4) and 0x07
        val mantissa = u and 0x0F
        val magnitude = (((mantissa shl 3) + 0x84) shl exponent) - 0x84
        return (if (sign != 0) -magnitude else magnitude).toShort()
    }

    fun decode(ulaw: ByteArray): ShortArray = ShortArray(ulaw.size) { decodeOne(ulaw[it]) }

    /** [clip] followed by [ms] of µ-law silence. */
    fun withTail(clip: ByteArray, ms: Int = TAIL_MS): ByteArray {
        val pad = RATE * ms / 1000
        return clip.copyOf(clip.size + pad).also { it.fill(SILENCE, clip.size) }
    }

    /** A TextToSpeech WAV, ready for the door: 8 kHz mono µ-law, without the tail. */
    fun wavToUlaw(wav: ByteArray): ByteArray {
        val pcm = mono(parseWav(wav))
        return encode(resample(pcm.samples, pcm.rate, RATE))
    }

    /** Length of a µ-law clip at 8 kHz. */
    fun durationMs(ulaw: ByteArray): Long = ulaw.size * 1000L / RATE
}
