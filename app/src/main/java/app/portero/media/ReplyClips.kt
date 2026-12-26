package app.portero.media

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import app.portero.data.QuickReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The phone has no speech engine: the reply has to be recorded. */
class TtsUnavailableException(message: String) : IOException(message)

/**
 * The audio of each quick reply (#60), as 8 kHz µ-law without the tail: the
 * user's own recording when there is one, otherwise a synthetic voice made
 * once with TextToSpeech and cached by the hash of its text.
 */
class ReplyClips(context: Context) {
    private val app = context.applicationContext
    private val recordings = File(app.filesDir, "replies")
    private val synthesized = File(app.cacheDir, "replies-tts")
    private val ttsLock = Mutex()

    fun recordingFile(id: String): File = File(recordings, "${safe(id)}.ulaw")

    fun hasRecording(id: String): Boolean = recordingFile(id).length() > 0

    fun saveRecording(id: String, ulaw: ByteArray) {
        recordings.mkdirs()
        val target = recordingFile(id)
        val tmp = File(recordings, "${safe(id)}.tmp")
        tmp.writeBytes(ulaw)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("could not store the recording")
        }
    }

    fun deleteRecording(id: String) {
        recordingFile(id).delete()
    }

    /** The clip for [reply]; synthesizing it the first time it is asked for. */
    suspend fun clip(reply: QuickReply): ByteArray = withContext(Dispatchers.IO) {
        val own = recordingFile(reply.id)
        if (own.length() > 0) return@withContext own.readBytes()
        val cached = File(synthesized, hash(reply.text) + ".ulaw")
        if (cached.length() > 0) return@withContext cached.readBytes()
        val ulaw = ttsLock.withLock { synthesize(reply.text) }
        synthesized.mkdirs()
        cached.writeBytes(ulaw)
        Log.i(TAG, "synthesized ${ulaw.size} bytes (${ReplyAudio.durationMs(ulaw)} ms) for ${reply.id}")
        ulaw
    }

    private suspend fun synthesize(text: String): ByteArray {
        val wav = File.createTempFile("reply", ".wav", app.cacheDir)
        try {
            val tts = withTimeout(TTS_TIMEOUT_MS) { openEngine() }
            try {
                chooseLanguage(tts)
                withTimeout(TTS_TIMEOUT_MS) { speakToFile(tts, text, wav) }
            } finally {
                tts.shutdown()
            }
            if (wav.length() == 0L) throw IOException("the speech engine wrote nothing")
            return ReplyAudio.wavToUlaw(wav.readBytes())
        } finally {
            wav.delete()
        }
    }

    private suspend fun openEngine(): TextToSpeech = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            var engine: TextToSpeech? = null
            engine = TextToSpeech(app) { status ->
                val tts = engine
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    cont.resume(tts)
                } else {
                    tts?.shutdown()
                    cont.resumeWithException(TtsUnavailableException("no speech engine ($status)"))
                }
            }
            cont.invokeOnCancellation { engine?.shutdown() }
        }
    }

    // Spanish from Spain first, as the rest of the app; an engine without it
    // speaks in its default language rather than not at all.
    private fun chooseLanguage(tts: TextToSpeech) {
        val result = runCatching { tts.setLanguage(SPANISH) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(TAG, "es-ES not available ($result), using the engine default")
            runCatching { tts.setLanguage(Locale.getDefault()) }
        }
    }

    private suspend fun speakToFile(tts: TextToSpeech, text: String, file: File) =
        suspendCancellableCoroutine { cont ->
            val utterance = "reply-${System.nanoTime()}"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == utterance && cont.isActive) cont.resume(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onError(utteranceId, TextToSpeech.ERROR)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == utterance && cont.isActive) {
                        cont.resumeWithException(IOException("speech engine error $errorCode"))
                    }
                }
            })
            val queued = tts.synthesizeToFile(text, Bundle(), file, utterance)
            if (queued != TextToSpeech.SUCCESS && cont.isActive) {
                cont.resumeWithException(TtsUnavailableException("the speech engine refused the text"))
            }
        }

    /** Drops synthesized clips and recordings no reply uses any more. */
    fun prune(replies: List<QuickReply>) {
        val texts = replies.map { hash(it.text) + ".ulaw" }.toSet()
        synthesized.listFiles()?.filter { it.name !in texts }?.forEach { it.delete() }
        val ids = replies.map { "${safe(it.id)}.ulaw" }.toSet()
        recordings.listFiles()?.filter { it.name !in ids }?.forEach { it.delete() }
    }

    private companion object {
        const val TAG = "ReplyClips"
        const val TTS_TIMEOUT_MS = 15_000L
        val SPANISH: Locale = Locale.forLanguageTag("es-ES")

        fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_")

        fun hash(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.trim().toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(32)
    }
}
