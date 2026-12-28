package app.portero.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.settingsStore by preferencesDataStore(name = "portero_settings")

/** One backend. Several houses mean several servers. */
@Serializable
data class Server(
    val name: String = "",
    val baseUrl: String = "",
    val token: String = "",
    /** Optional backend ADMIN_TOKENS entry: manages people, cards and motion. */
    val adminToken: String = "",
    /** Plate label; blank means "use the position" (see [DoorBadge.of]). */
    val badge: String = "",
    /** Index into [DoorBadge.PALETTE]; -1 means "pick by position". */
    val color: Int = -1,
    /** "Sonar en este móvil": off keeps listening and logging, without the call. */
    val ring: Boolean = true,
    /** Ringtone volume for this door, 0-100 % of the phone's ring volume. */
    val ringVolume: Int = 100,
    /** "Silenciar llamadas": the call still shows, without tone or vibration. */
    val silent: Boolean = false,
    /** Motion and door notifications from this door. */
    val alerts: Boolean = true,
    /**
     * Quiet hours in minutes since midnight; negative means off. Inside the
     * range nothing sounds or buzzes for this door: calls and alerts still
     * show, without tone.
     */
    val quietFrom: Int = -1,
    val quietTo: Int = -1,
) {
    /** Whether [minuteOfDay] falls inside this door's quiet hours. */
    fun quietAt(minuteOfDay: Int): Boolean = QuietHours.active(quietFrom, quietTo, minuteOfDay)
    val configured: Boolean get() = baseUrl.isNotBlank() && token.isNotBlank()

    val admin: Boolean get() = configured && adminToken.isNotBlank()

    /** What a listener depends on; name, plate and ringing can change under it. */
    fun connection(): Triple<String, String, String> = Triple(normalizedBase(), token, adminToken)

    fun usersUrl(): String = normalizedBase() + "/api/users"

    fun userUrl(employeeNo: String): String = usersUrl() + "/" + employeeNo

    fun userCardsUrl(employeeNo: String): String = userUrl(employeeNo) + "/cards"

    fun cardUrl(cardNo: String): String = normalizedBase() + "/api/cards/" + cardNo

    fun captureUrl(): String = normalizedBase() + "/api/cards/capture"

    fun motionUrl(): String = normalizedBase() + "/api/motion"

    fun audioUrl(): String = normalizedBase() + "/api/audio"

    fun tokensUrl(): String = normalizedBase() + "/api/tokens"

    fun tokenUrl(id: String): String = tokensUrl() + "/" + id

    fun infoUrl(): String = normalizedBase() + "/api/info"

    fun normalizedBase(): String = baseUrl.trim().trimEnd('/')

    fun devicesUrl(): String = normalizedBase() + "/api/devices"

    fun stateUrl(): String = normalizedBase() + "/api/state"

    fun capabilitiesUrl(): String = normalizedBase() + "/api/capabilities"

    fun eventsUrl(): String = normalizedBase() + "/api/events"

    fun alertsUrl(): String = normalizedBase() + "/api/alerts"

    fun streamUrl(): String = normalizedBase() + "/api/stream"

    fun historyUrl(limit: Int = 20, major: Int = 0): String =
        normalizedBase() + "/api/history?limit=" + limit + "&major=" + major

    fun actionUrl(): String = normalizedBase() + "/api/action"

    fun talkUrl(): String = normalizedBase() + "/api/talk"

    fun snapshotUrl(deviceId: String): String =
        normalizedBase() + "/api/devices/" + deviceId + "/snapshot.jpg"

    /**
     * Live picture and sound as one endless fragmented MP4. go2rtc's HLS keeps a
     * two-segment window that only moves when a segment is fetched, and
     * ExoPlayer stalls on it (#67); the MP4 stream has no window at all.
     */
    fun liveUrl(stream: String): String =
        normalizedBase() + "/go2rtc/api/stream.mp4?src=" + stream
}

@Serializable
data class Device(
    val id: String = "",
    val name: String = "",
    val kind: String = "camera",
    val camera: String = "",
    val stream: String = "",
) {
    val doorbell: Boolean get() = kind == "doorbell"
}

class SettingsRepository(private val context: Context) {
    private val serversKey = stringPreferencesKey("servers")
    private val legacyUrlKey = stringPreferencesKey("base_url")
    private val legacyTokenKey = stringPreferencesKey("token")
    private val json = Json { ignoreUnknownKeys = true }

    val servers: Flow<List<Server>> = context.settingsStore.data.map { prefs ->
        val raw = prefs[serversKey]
        if (!raw.isNullOrBlank()) {
            runCatching { json.decodeFromString<List<Server>>(raw) }.getOrDefault(emptyList())
        } else {
            // Migrate the single-server settings written by earlier versions.
            val url = prefs[legacyUrlKey].orEmpty()
            val token = prefs[legacyTokenKey].orEmpty()
            if (url.isNotBlank() && token.isNotBlank()) listOf(Server("Casa", url, token)) else emptyList()
        }
    }

    suspend fun save(servers: List<Server>) {
        context.settingsStore.edit { prefs ->
            prefs[serversKey] = json.encodeToString(servers)
        }
    }

    suspend fun upsert(server: Server) {
        val current = serversSnapshot()
        val index = current.indexOfFirst { it.normalizedBase() == server.normalizedBase() }
        val next = if (index >= 0) {
            current.toMutableList().also { it[index] = server }
        } else {
            current + server
        }
        save(next)
    }

    /** Save [server] in the place of the one at [oldBase], which may differ when the address changed. */
    suspend fun replace(oldBase: String, server: Server) {
        val current = serversSnapshot()
        val index = current.indexOfFirst { it.normalizedBase() == oldBase.trim().trimEnd('/') }
        if (index < 0) return upsert(server)
        val next = current.toMutableList().also { it[index] = server }
            .filterIndexed { i, it -> i == index || it.normalizedBase() != server.normalizedBase() }
        save(next)
    }

    suspend fun remove(baseUrl: String) {
        val next = serversSnapshot().filterNot { it.normalizedBase() == baseUrl.trim().trimEnd('/') }
        save(next)
    }

    private suspend fun serversSnapshot(): List<Server> = servers.first()

    /**
     * Revision of the setup checklist the user already went through. A revision
     * rather than a flag so the checklist shows once more after an upgrade that
     * adds a step, and not on every upgrade. 0 means never seen.
     */
    val setupSeenRevision: Flow<Int> = context.settingsStore.data.map { it[setupSeenKey] ?: 0 }

    suspend fun markSetupSeen(revision: Int) {
        context.settingsStore.edit { it[setupSeenKey] = revision }
    }

    /** The vendor launch switch cannot be read, so the user's word is stored. */
    val vendorAutostartConfirmed: Flow<Boolean> =
        context.settingsStore.data.map { it[vendorConfirmedKey] ?: false }

    suspend fun setVendorAutostartConfirmed(confirmed: Boolean) {
        context.settingsStore.edit { it[vendorConfirmedKey] = confirmed }
    }

    /** Theme choice: "system" (default), "light" or "dark". */
    val appearance: Flow<String> = context.settingsStore.data.map { it[appearanceKey] ?: "system" }

    suspend fun setAppearance(wire: String) {
        context.settingsStore.edit { it[appearanceKey] = wire }
    }

    /** Accent colour: "slate" (default), "system", "blue", "green", "orange" or "purple". */
    val accent: Flow<String> = context.settingsStore.data.map { it[accentKey] ?: "slate" }

    suspend fun setAccent(wire: String) {
        context.settingsStore.edit { it[accentKey] = wire }
    }

    /** Ask GitHub for a newer release when the app starts. On by default. */
    val updateCheckOnStart: Flow<Boolean> = context.settingsStore.data.map { it[updateOnStartKey] ?: true }

    suspend fun setUpdateCheckOnStart(on: Boolean) {
        context.settingsStore.edit { it[updateOnStartKey] = on }
    }

    /** Quick replies (#60); the built-in ones until the user saves a list. */
    val quickReplies: Flow<List<QuickReply>> = context.settingsStore.data.map { prefs ->
        val raw = prefs[quickRepliesKey] ?: return@map QuickReplies.DEFAULTS
        runCatching { QuickReplies.clean(json.decodeFromString<List<QuickReply>>(raw)) }
            .getOrDefault(QuickReplies.DEFAULTS)
    }

    suspend fun saveQuickReplies(replies: List<QuickReply>) {
        context.settingsStore.edit { it[quickRepliesKey] = json.encodeToString(QuickReplies.clean(replies)) }
    }

    private companion object {
        val quickRepliesKey = stringPreferencesKey("quick_replies")
        val accentKey = stringPreferencesKey("accent")
        val updateOnStartKey = booleanPreferencesKey("update_check_on_start")
        val appearanceKey = stringPreferencesKey("appearance")
        val setupSeenKey = intPreferencesKey("setup_seen_version")
        val vendorConfirmedKey = booleanPreferencesKey("vendor_autostart_confirmed")
    }
}
