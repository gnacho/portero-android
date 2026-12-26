package app.portero.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** What the record button shows. */
sealed interface ClipState {
    data object Idle : ClipState

    data class Recording(val startedAtMillis: Long) : ClipState

    /** The clip is in the gallery under [name]. */
    data class Saved(val name: String) : ClipState

    data object Failed : ClipState
}

/**
 * Records the live stream with its audio (#87). The backend's `stream.mp4` is fragmented
 * MP4 (H.264 + AAC) that stays playable wherever it is cut, so a second request to the
 * same stream is written to the gallery as it comes, without transcoding.
 */
class ClipRecorder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val client: OkHttpClient = sharedClient,
) {
    private val _state = MutableStateFlow<ClipState>(ClipState.Idle)
    val state: StateFlow<ClipState> = _state.asStateFlow()

    private var job: Job? = null
    @Volatile private var call: Call? = null

    val recording: Boolean get() = _state.value is ClipState.Recording

    fun start(url: String, token: String) {
        if (job?.isActive == true) return
        _state.value = ClipState.Recording(System.currentTimeMillis())
        job = scope.launch(Dispatchers.IO) {
            val name = clipName(LocalDateTime.now())
            _state.value = runCatching { record(url, token, name) }
                .onFailure { Log.w(TAG, "recording failed", it) }
                .getOrElse { ClipState.Failed }
        }
    }

    fun stop() {
        // Cancelling the request ends the blocking read; record() then publishes the file.
        call?.cancel()
    }

    /** The message was shown: back to the plain button. */
    fun acknowledge() {
        if (_state.value !is ClipState.Recording) _state.value = ClipState.Idle
    }

    private suspend fun record(url: String, token: String, name: String): ClipState {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Portero")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val item: Uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("The gallery refused the new clip")
        var written = 0L
        try {
            val request = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
            val call = client.newCall(request).also { this.call = it }
            val started = System.currentTimeMillis()
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) throw IOException("Live stream answered ${response.code}")
                    val out = resolver.openOutputStream(item) ?: throw IOException("Cannot write the clip")
                    out.use {
                        val input = response.body.byteStream()
                        val buffer = ByteArray(64 * 1024)
                        while (coroutineContext.isActive && System.currentTimeMillis() - started < MAX_MILLIS) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            it.write(buffer, 0, n)
                            written += n
                        }
                    }
                }
            } catch (e: IOException) {
                // Stop cancels the call mid-read: that is how a recording ends.
                if (!call.isCanceled() || written == 0L) throw e
            } finally {
                this.call = null
            }
            if (written == 0L) throw IOException("Nothing arrived from the live stream")
            resolver.update(item, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            Log.i(TAG, "saved $name ($written bytes)")
            return ClipState.Saved(name)
        } catch (e: Exception) {
            resolver.delete(item, null, null)
            throw e
        }
    }

    companion object {
        private const val TAG = "ClipRecorder"

        /** A forgotten recording must not fill the phone. */
        const val MAX_MILLIS = 10 * 60 * 1000L

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        }

        private val NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        fun clipName(at: LocalDateTime): String = "portero-${NAME.format(at)}.mp4"

        /** "m:ss" of a running recording. */
        fun elapsed(millis: Long): String {
            val seconds = (millis / 1000).coerceAtLeast(0)
            return "%d:%02d".format(seconds / 60, seconds % 60)
        }
    }
}
