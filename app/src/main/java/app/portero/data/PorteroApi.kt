package app.portero.data

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * An HTTP failure the caller can reason about. Retrying is pointless for some
 * codes and harmful for others: the backend blocks an address after ten failed
 * logins, so a loop hammering a rejected token locks the phone out for fifteen
 * minutes at a time.
 */
class HttpStatusException(
    val code: Int,
    val retryAfterSeconds: Long? = null,
) : IOException("http $code") {

    /** A credential problem: nothing changes by asking again. */
    val isAuthFailure: Boolean get() = code == 401 || code == 403

    /** Blocked or throttled: ask again, but only when told to. */
    val isThrottled: Boolean get() = code == 429 || code == 503

    /**
     * Somebody else is already talking. The doorbell has one two-way audio
     * channel, so a second phone or the official app holding it is a normal
     * thing to run into, and the answer is to wait rather than to worry.
     */
    val isChannelBusy: Boolean get() = code == 409

    companion object {
        fun from(response: Response): HttpStatusException {
            val retry = response.header("Retry-After")?.trim()?.toLongOrNull()
            return HttpStatusException(response.code, retry)
        }
    }
}

/**
 * An admin call the backend or the station refused, with the sentence the
 * backend wrote for people (`error`) and its stable code (`code`).
 */
class AdminException(val status: Int, val apiCode: String, message: String) : IOException(message)

/** One item of the merged stream: the call state or a doorbell alert. */
sealed interface LiveEvent {
    data class State(val state: CallEvent) : LiveEvent

    data class Alert(val alert: DoorbellAlert) : LiveEvent
}

class PorteroApi(private val client: OkHttpClient = defaultClient()) {

    private val json = Json { ignoreUnknownKeys = true }

    fun devices(server: Server): List<Device> {
        val request = Request.Builder()
            .url(server.devicesUrl())
            .header("Authorization", "Bearer ${server.token}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException.from(response)
            return json.decodeFromString<List<Device>>(response.body.string())
        }
    }

    fun snapshot(server: Server, deviceId: String): ByteArray = snapshotTaken(server, deviceId).first

    /**
     * The picture and when it was taken, if the server says (`X-Image-At`, a
     * Wi-Box door serves the last real picture it kept). Null means just now.
     */
    fun snapshotTaken(server: Server, deviceId: String): Pair<ByteArray, Long?> {
        val request = Request.Builder()
            .url(server.snapshotUrl(deviceId))
            .header("Authorization", "Bearer ${server.token}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException.from(response)
            val at = response.header("X-Image-At")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
            return response.body.bytes() to at
        }
    }

    fun events(server: Server): Flow<CallEvent> =
        sse(server.eventsUrl(), server.token) { _, data ->
            runCatching { json.decodeFromString<CallEvent>(data) }.getOrNull()
        }

    fun alerts(server: Server): Flow<DoorbellAlert> =
        sse(server.alertsUrl(), server.token) { _, data ->
            runCatching { json.decodeFromString<DoorbellAlert>(data) }.getOrNull()
        }

    /**
     * One stream carrying both the call state and the doorbell alerts
     * (`/api/stream`, gnacho/portero#102). A server that predates it answers
     * 404 and the caller falls back to [events] and [alerts].
     */
    fun stream(server: Server): Flow<LiveEvent> =
        sse(server.streamUrl(), server.token) { type, data ->
            when (type) {
                "state" -> runCatching { json.decodeFromString<CallEvent>(data) }.getOrNull()?.let(LiveEvent::State)
                "alert" -> runCatching { json.decodeFromString<DoorbellAlert>(data) }.getOrNull()?.let(LiveEvent::Alert)
                else -> null
            }
        }

    private fun <T : Any> sse(url: String, token: String, decode: (String?, String) -> T?): Flow<T> = callbackFlow {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .build()

        val listener = object : EventSourceListener() {
            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                val parsed = decode(type, data) ?: return
                trySend(parsed)
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                // The status matters to the retry policy, so it travels with
                // the error instead of being flattened into a message.
                val failure = when {
                    response != null -> HttpStatusException.from(response)
                    t != null -> t
                    else -> IOException("events stream failed")
                }
                close(failure)
            }

            // A clean end (backend restart, proxy, frp) only calls onClosed.
            // Without closing here the flow waited forever: the listener
            // believed it was connected and the phone stopped ringing (#96).
            override fun onClosed(eventSource: EventSource) {
                close(IOException("events stream closed by the server"))
            }
        }

        val source = EventSources.createFactory(client).newEventSource(request, listener)
        awaitClose { source.cancel() }
    }

    suspend fun history(server: Server, limit: Int = 20, major: Int = 0): AccessHistory {
        val request = Request.Builder()
            .url(server.historyUrl(limit, major))
            .header("Authorization", "Bearer ${server.token}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException.from(response)
            return json.decodeFromString<AccessHistory>(response.body.string())
        }
    }

    /**
     * What the door can do. Asked with the admin token when there is one, so
     * the answer includes cards. A backend from before the endpoint answers 404
     * and gets the defaults it always had.
     */
    suspend fun capabilities(server: Server): DoorCapabilities {
        val request = Request.Builder()
            .url(server.capabilitiesUrl())
            .header("Authorization", "Bearer ${server.adminToken.ifBlank { server.token }}")
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return DoorCapabilities.defaults(server)
            if (!response.isSuccessful) throw HttpStatusException.from(response)
            return json.decodeFromString<DoorCapabilities>(response.body.string())
        }
    }

    suspend fun state(server: Server): CallEvent {
        val request = Request.Builder()
            .url(server.stateUrl())
            .header("Authorization", "Bearer ${server.token}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException.from(response)
            val body = response.body.string()
            return json.decodeFromString<CallEvent>(body)
        }
    }

    suspend fun action(server: Server, action: CallAction) {
        val payload = """{"action":"${action.wire}"}""".toRequestBody(JSON)
        val request = Request.Builder()
            .url(server.actionUrl())
            .header("Authorization", "Bearer ${server.token}")
            .post(payload)
            .build()
        val http = client.newBuilder().readTimeout(action.readTimeoutSeconds, TimeUnit.SECONDS).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException.from(response)
        }
    }

    // --- Admin: people, cards and motion detection (needs Server.adminToken) ---

    private fun admin(server: Server, url: String): Request.Builder =
        Request.Builder().url(url).header("Authorization", "Bearer ${server.adminToken}")

    private fun adminCall(request: Request, timeoutSeconds: Long = 0): String {
        val http = if (timeoutSeconds > 0) {
            client.newBuilder().readTimeout(timeoutSeconds, TimeUnit.SECONDS).build()
        } else {
            client
        }
        http.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                val err = runCatching { json.decodeFromString<ApiError>(body) }.getOrNull()
                if (err != null && err.error.isNotBlank()) {
                    throw AdminException(response.code, err.code, err.error)
                }
                throw HttpStatusException.from(response)
            }
            return body
        }
    }

    fun people(server: Server): List<StationPerson> =
        json.decodeFromString<StationPeople>(adminCall(admin(server, server.usersUrl()).build(), 40)).users

    fun addPerson(server: Server, name: String, validTo: String = ""): String {
        val payload = buildJsonObject {
            put("name", name)
            if (validTo.isNotBlank()) put("validTo", validTo)
        }.toString().toRequestBody(JSON)
        val body = adminCall(admin(server, server.usersUrl()).post(payload).build(), 40)
        return json.decodeFromString<Map<String, String>>(body)["employeeNo"].orEmpty()
    }

    fun deletePerson(server: Server, employeeNo: String) {
        adminCall(admin(server, server.userUrl(employeeNo)).delete().build(), 20)
    }

    fun addCard(server: Server, employeeNo: String, cardNo: String) {
        val payload = buildJsonObject { put("cardNo", cardNo) }.toString().toRequestBody(JSON)
        adminCall(admin(server, server.userCardsUrl(employeeNo)).post(payload).build(), 20)
    }

    fun deleteCard(server: Server, cardNo: String) {
        adminCall(admin(server, server.cardUrl(cardNo)).delete().build(), 20)
    }

    /** Waits (about 10 s on the station) for a card at the door reader. */
    fun captureCard(server: Server): String {
        val empty = ByteArray(0).toRequestBody(JSON)
        val body = adminCall(admin(server, server.captureUrl()).post(empty).build(), 60)
        return json.decodeFromString<Map<String, String>>(body)["cardNo"].orEmpty()
    }

    fun motion(server: Server): MotionConfig =
        json.decodeFromString(adminCall(admin(server, server.motionUrl()).build(), 20))

    fun setMotion(server: Server, config: MotionConfig): MotionConfig {
        val payload = json.encodeToString(MotionConfig.serializer(), config).toRequestBody(JSON)
        return json.decodeFromString(adminCall(admin(server, server.motionUrl()).put(payload).build(), 20))
    }

    // --- Admin: who may use the door (backend tokens) ---

    fun accessTokens(server: Server): AccessTokens =
        json.decodeFromString(adminCall(admin(server, server.tokensUrl()).build(), 20))

    /** The answer carries the new secret in [AccessToken.token], this one time only. */
    fun createAccess(server: Server, name: String, scope: String, expiresAt: String?): AccessToken {
        val payload = buildJsonObject {
            put("name", name)
            put("scope", scope)
            if (expiresAt != null) put("expires_at", expiresAt)
        }.toString().toRequestBody(JSON)
        return json.decodeFromString(adminCall(admin(server, server.tokensUrl()).post(payload).build(), 20))
    }

    /**
     * Changes what is given: a null [name] or [scope] stays as it is. [expiry]
     * null keeps the expiry, an empty string removes it, anything else is the
     * new RFC 3339 instant.
     */
    fun updateAccess(server: Server, id: String, name: String? = null, scope: String? = null, expiry: String? = null): AccessToken {
        val payload = buildJsonObject {
            if (name != null) put("name", name)
            if (scope != null) put("scope", scope)
            when {
                expiry == null -> Unit
                expiry.isEmpty() -> put("expires_at", JsonNull)
                else -> put("expires_at", expiry)
            }
        }.toString().toRequestBody(JSON)
        return json.decodeFromString(adminCall(admin(server, server.tokenUrl(id)).patch(payload).build(), 20))
    }

    fun revokeAccess(server: Server, id: String) {
        adminCall(admin(server, server.tokenUrl(id)).delete().build(), 20)
    }

    /** Any token may read the station volumes; changing them needs the admin one. */
    fun audio(server: Server): StationAudio = getJson(server, server.audioUrl())

    fun setAudio(server: Server, audio: StationAudio): StationAudio {
        val payload = json.encodeToString(StationAudio.serializer(), audio).toRequestBody(JSON)
        return json.decodeFromString(adminCall(admin(server, server.audioUrl()).put(payload).build(), 20))
    }

    /** Null on a backend from before `/api/info`. */
    fun info(server: Server): ServerInfo? =
        runCatching { getJson<ServerInfo>(server, server.infoUrl()) }
            .getOrElse { if (it is HttpStatusException && it.code == 404) null else throw it }

    private inline fun <reified T> getJson(server: Server, url: String): T {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${server.adminToken.ifBlank { server.token }}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException.from(response)
            return json.decodeFromString<T>(response.body.string())
        }
    }

    fun talkRequest(server: Server, body: RequestBody): Request =
        Request.Builder()
            .url(server.talkUrl())
            .header("Authorization", "Bearer ${server.token}")
            .header("Content-Type", "audio/basic")
            .post(body)
            .build()

    fun startTalk(server: Server, body: RequestBody, onDone: (Throwable?) -> Unit): Call {
        android.util.Log.i("PorteroApi", "talk: opening ${server.talkUrl()}")
        val call = client.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(0, TimeUnit.MILLISECONDS)
            .build()
            .newCall(talkRequest(server, body))
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                android.util.Log.w("PorteroApi", "talk failed: ${e::class.simpleName}: ${e.message}", e)
                onDone(e)
            }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    android.util.Log.i("PorteroApi", "talk closed with ${it.code}")
                    onDone(if (it.isSuccessful) null else HttpStatusException.from(it))
                }
            }
        })
        return call
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }
}
