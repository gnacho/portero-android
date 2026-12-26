package app.portero

import app.portero.data.HttpStatusException
import app.portero.data.QuickReplies
import app.portero.data.QuickReply
import app.portero.media.ReplyAudio
import app.portero.media.ReplyEvent
import app.portero.media.ReplyMachine
import app.portero.media.ReplyState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class QuickReplyTest {

    private fun wav(samples: ShortArray, rate: Int, channels: Int = 1, dataSize: Int? = null, extraChunk: Boolean = false): ByteArray {
        val extra = if (extraChunk) 8 + 3 + 1 else 0
        val data = samples.size * 2
        val buf = ByteBuffer.allocate(44 + extra + data).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + extra + data).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(channels.toShort()).putInt(rate).putInt(rate * channels * 2)
            .putShort((channels * 2).toShort()).putShort(16)
        if (extraChunk) {
            // An odd-sized chunk, padded to even, before the data.
            buf.put("LIST".toByteArray()).putInt(3).put(byteArrayOf(1, 2, 3, 0))
        }
        buf.put("data".toByteArray()).putInt(dataSize ?: data)
        samples.forEach { buf.putShort(it) }
        return buf.array()
    }

    // --- WAV

    @Test
    fun `parses a mono 16-bit wav`() {
        val pcm = ReplyAudio.parseWav(wav(shortArrayOf(1, -2, 300), 22050))
        assertEquals(22050, pcm.rate)
        assertEquals(1, pcm.channels)
        assertArrayEquals(shortArrayOf(1, -2, 300), pcm.samples)
    }

    @Test
    fun `skips unknown chunks with padding`() {
        val pcm = ReplyAudio.parseWav(wav(shortArrayOf(5, 6), 16000, extraChunk = true))
        assertArrayEquals(shortArrayOf(5, 6), pcm.samples)
    }

    @Test
    fun `data of unknown size runs to the end of the file`() {
        val pcm = ReplyAudio.parseWav(wav(shortArrayOf(7, 8, 9), 24000, dataSize = 0))
        assertArrayEquals(shortArrayOf(7, 8, 9), pcm.samples)
        val streamed = ReplyAudio.parseWav(wav(shortArrayOf(7, 8, 9), 24000, dataSize = -1))
        assertArrayEquals(shortArrayOf(7, 8, 9), streamed.samples)
    }

    @Test
    fun `stereo is averaged to mono`() {
        val pcm = ReplyAudio.mono(ReplyAudio.parseWav(wav(shortArrayOf(100, 300, -100, -300), 8000, channels = 2)))
        assertArrayEquals(shortArrayOf(200, -200), pcm.samples)
    }

    @Test(expected = IOException::class)
    fun `rejects what is not a wav`() {
        ReplyAudio.parseWav("hello world, not audio".toByteArray())
    }

    @Test(expected = IOException::class)
    fun `rejects 8-bit samples`() {
        val bytes = wav(shortArrayOf(1, 2), 8000)
        bytes[34] = 8
        ReplyAudio.parseWav(bytes)
    }

    // --- Resampling

    @Test
    fun `same rate is a copy`() {
        val input = shortArrayOf(1, 2, 3)
        assertArrayEquals(input, ReplyAudio.resample(input, 8000, 8000))
    }

    @Test
    fun `downsampling keeps the duration and a constant level`() {
        val input = ShortArray(24000) { 1000 }
        val out = ReplyAudio.resample(input, 24000, 8000)
        assertEquals(8000, out.size)
        assertTrue(out.all { it.toInt() == 1000 })
    }

    @Test
    fun `downsampling averages the samples it covers`() {
        val out = ReplyAudio.resample(shortArrayOf(0, 300, 600, 900, 1200, 1500), 24000, 8000)
        assertArrayEquals(shortArrayOf(300, 1200), out)
    }

    @Test
    fun `non integer ratios round the length up`() {
        val out = ReplyAudio.resample(ShortArray(22050) { 50 }, 22050, 8000)
        assertEquals(8000, out.size)
        assertTrue(out.all { it.toInt() == 50 })
    }

    @Test
    fun `upsampling interpolates linearly`() {
        val out = ReplyAudio.resample(shortArrayOf(0, 100), 4000, 8000)
        assertArrayEquals(shortArrayOf(0, 50, 100, 100), out)
    }

    // --- µ-law and tail

    @Test
    fun `tail adds 300 ms of ulaw silence`() {
        val clip = byteArrayOf(1, 2, 3)
        val out = ReplyAudio.withTail(clip)
        assertEquals(3 + 2400, out.size)
        assertArrayEquals(clip, out.copyOf(3))
        assertTrue(out.drop(3).all { it == ReplyAudio.SILENCE })
        assertEquals(0.toShort(), ReplyAudio.decodeOne(ReplyAudio.SILENCE))
    }

    @Test
    fun `decode inverts encode within ulaw precision`() {
        for (v in listOf(0, 50, -50, 1000, -1000, 12000, -12000, 32000, -32000)) {
            val back = ReplyAudio.decodeOne(ReplyAudio.encode(shortArrayOf(v.toShort()))[0]).toInt()
            val tolerance = maxOf(8, kotlin.math.abs(v) / 16)
            assertTrue("$v came back as $back", kotlin.math.abs(back - v) <= tolerance)
        }
    }

    @Test
    fun `a 24 kHz wav becomes 8 kHz ulaw of the same duration`() {
        val ulaw = ReplyAudio.wavToUlaw(wav(ShortArray(12000), 24000))
        assertEquals(4000, ulaw.size)
        assertEquals(500L, ReplyAudio.durationMs(ulaw))
        assertTrue(ulaw.all { it == ReplyAudio.SILENCE })
    }

    // --- State machine

    private fun run(vararg events: ReplyEvent): ReplyState =
        events.fold(ReplyState.Idle as ReplyState) { s, e -> ReplyMachine.next(s, e) }

    @Test
    fun `a reply goes preparing, playing and back to idle`() {
        assertEquals(ReplyState.Preparing("a"), run(ReplyEvent.Pick("a")))
        assertEquals(ReplyState.Playing("a"), run(ReplyEvent.Pick("a"), ReplyEvent.Ready))
        assertEquals(ReplyState.Idle, run(ReplyEvent.Pick("a"), ReplyEvent.Ready, ReplyEvent.Sent))
    }

    @Test
    fun `a busy channel ends in busy`() {
        assertEquals(ReplyState.Busy, run(ReplyEvent.Pick("a"), ReplyEvent.Ready, ReplyEvent.ChannelBusy))
    }

    @Test
    fun `cancelling while preparing or playing ends in cancelled`() {
        assertEquals(ReplyState.Cancelled, run(ReplyEvent.Pick("a"), ReplyEvent.Cancel))
        assertEquals(ReplyState.Cancelled, run(ReplyEvent.Pick("a"), ReplyEvent.Ready, ReplyEvent.Cancel))
    }

    @Test
    fun `a failure while preparing ends in failed`() {
        assertEquals(ReplyState.Failed("tts"), run(ReplyEvent.Pick("a"), ReplyEvent.Error("tts")))
    }

    @Test
    fun `a second pick while one plays is ignored`() {
        assertEquals(ReplyState.Playing("a"), run(ReplyEvent.Pick("a"), ReplyEvent.Ready, ReplyEvent.Pick("b")))
    }

    @Test
    fun `late events after the end change nothing`() {
        assertEquals(ReplyState.Cancelled, run(ReplyEvent.Pick("a"), ReplyEvent.Cancel, ReplyEvent.Ready, ReplyEvent.Sent))
        assertEquals(ReplyState.Idle, run(ReplyEvent.Cancel, ReplyEvent.Sent, ReplyEvent.ChannelBusy))
    }

    @Test
    fun `a new pick starts again after busy, failed or cancelled`() {
        assertEquals(ReplyState.Preparing("b"), run(ReplyEvent.Pick("a"), ReplyEvent.ChannelBusy, ReplyEvent.Pick("b")))
        assertEquals(ReplyState.Preparing("b"), run(ReplyEvent.Pick("a"), ReplyEvent.Cancel, ReplyEvent.Pick("b")))
    }

    @Test
    fun `only preparing and playing are active`() {
        assertTrue(ReplyState.Preparing("a").active)
        assertTrue(ReplyState.Playing("a").active)
        assertFalse(ReplyState.Idle.active)
        assertFalse(ReplyState.Busy.active)
        assertFalse(ReplyState.Cancelled.active)
        assertFalse(ReplyState.Failed("x").active)
    }

    @Test
    fun `the end of the talk request maps to an event`() {
        assertEquals(ReplyEvent.Sent, ReplyMachine.outcome(null))
        assertEquals(ReplyEvent.ChannelBusy, ReplyMachine.outcome(HttpStatusException(409)))
        assertEquals(ReplyEvent.Cancel, ReplyMachine.outcome(IOException("Canceled")))
        assertEquals(ReplyEvent.Error("http 500"), ReplyMachine.outcome(HttpStatusException(500)))
    }

    // --- The list

    @Test
    fun `defaults are three spanish replies`() {
        assertEquals(listOf("Ahora voy", "Déjelo en el buzón, por favor", "Ahora no puedo atender"), QuickReplies.DEFAULTS.map { it.text })
    }

    @Test
    fun `the list holds at most six`() {
        var list = QuickReplies.DEFAULTS
        repeat(10) { list = QuickReplies.add(list, "r$it", "id$it") }
        assertEquals(QuickReplies.MAX, list.size)
    }

    @Test
    fun `blank texts are dropped and long ones capped`() {
        val list = QuickReplies.clean(listOf(QuickReply("a", "  "), QuickReply("b", " hola "), QuickReply("c", "x".repeat(200))))
        assertEquals(listOf("hola", "x".repeat(QuickReplies.MAX_TEXT)), list.map { it.text })
    }

    @Test
    fun `edit and remove act on the id`() {
        val edited = QuickReplies.edit(QuickReplies.DEFAULTS, "default-coming", "Ya bajo")
        assertEquals("Ya bajo", edited.first().text)
        assertEquals(2, QuickReplies.remove(edited, "default-busy").size)
    }
}
