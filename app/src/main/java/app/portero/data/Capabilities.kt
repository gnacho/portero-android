package app.portero.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

/** What one door can do, as `GET /api/capabilities` publishes it. */
@Serializable
data class DoorCapabilities(
    val type: String = TYPE_HIKVISION,
    val capabilities: List<String> = emptyList(),
    val admin: Boolean = false,
    /** "full", or "open" for a token that may only see the door and open it. */
    val scope: String = SCOPE_FULL,
) {
    /** This phone's token only opens the door: no video, talking, history or settings. */
    val limited: Boolean get() = scope == SCOPE_OPEN

    fun has(name: String): Boolean = name in capabilities && (!limited || name in OPEN_SCOPE)

    val canTalk: Boolean get() = has(TALK)
    val canAnswer: Boolean get() = has(ANSWER)
    val canKeepOpen: Boolean get() = has(KEEP_OPEN)
    val hasHistory: Boolean get() = has(HISTORY)
    val hasMotion: Boolean get() = has(MOTION)

    val hasAudio: Boolean get() = has(AUDIO)
    val hasCards: Boolean get() = has(CARDS)

    /** The door sleeps (Wi-Box): open may answer "asleep" and live video wakes it first. */
    val sleeps: Boolean get() = has(WAKE)

    companion object {
        const val TYPE_HIKVISION = "hikvision"
        const val TYPE_HOME_ASSISTANT = "home_assistant"
        const val TYPE_FERMAX_WIBOX = "fermax_wibox"

        const val RING = "ring"
        const val OPEN = "open"
        const val DOOR_STATE = "door_state"
        const val KEEP_OPEN = "keep_open"
        const val VIDEO = "video"
        const val LISTEN = "listen"
        const val TALK = "talk"
        const val ANSWER = "answer"
        const val HISTORY = "history"
        const val MOTION = "motion"
        const val CARDS = "cards"
        const val AUDIO = "audio"
        const val WAKE = "wake"

        /** What a token limited to opening keeps; the server filters the same way. */
        val OPEN_SCOPE = setOf(RING, OPEN, DOOR_STATE, WAKE)

        /** In the order the door settings list them. */
        val ALL = listOf(RING, OPEN, DOOR_STATE, KEEP_OPEN, VIDEO, LISTEN, TALK, ANSWER, HISTORY, MOTION, CARDS)

        /**
         * A backend from before the endpoint only ever drove a Hikvision station,
         * with everything the app already used. Cards still need an admin token.
         */
        fun defaults(server: Server): DoorCapabilities = DoorCapabilities(
            type = TYPE_HIKVISION,
            capabilities = ALL.filter { it != CARDS || server.admin },
            admin = server.admin,
        )
    }
}

/** Capabilities of the saved doors, keyed by [Server.normalizedBase]. */
object Capabilities {
    private val known = MutableStateFlow<Map<String, DoorCapabilities>>(emptyMap())
    val state: StateFlow<Map<String, DoorCapabilities>> = known.asStateFlow()

    fun of(server: Server): DoorCapabilities = known.value[server.normalizedBase()] ?: DoorCapabilities.defaults(server)

    fun put(server: Server, caps: DoorCapabilities) {
        known.update { it + (server.normalizedBase() to caps) }
    }

    /** Ask every door; a door that cannot be reached keeps what was known. */
    suspend fun refresh(api: PorteroApi, servers: List<Server>) {
        for (server in servers.filter { it.configured }) {
            runCatching { api.capabilities(server) }.onSuccess { put(server, it) }
        }
    }
}
