package app.portero.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CallerInfo(
    val buildingNo: Int = 0,
    val floorNo: Int = 0,
    val zoneNo: Int = 0,
    val unitNo: Int = 0,
    val devNo: Int = 0,
    val devType: Int = 0,
    val lockNum: Int = 0,
    val status: String = "",
)

/**
 * Access controller mode and door contact from `/api/state`. `lock` is the
 * relay (0 locked, 1 open), `status` the mode (2 always open, 4 controlled)
 * and `magnet` the door contact (0 closed, 1 open).
 *
 * [isOpen] ignores `magnet`: with no contact wired to the input, the usual
 * case, the doorbell reports the door open all the time.
 */
@Serializable
data class DoorStatus(
    val lock: Int = 0,
    val status: Int = 4,
    val magnet: Int = 0,
    val net: String = "",
) {
    val alwaysOpen: Boolean get() = status == 2
    val isOpen: Boolean get() = lock == 1
}

@Serializable
data class CallEvent(
    val call: String = "idle",
    val camera: String = "unknown",
    val relay: String = "off",
    val online: Boolean = false,
    @SerialName("updated_at") val updatedAt: String = "",
    val errors: List<String> = emptyList(),
    val caller: CallerInfo? = null,
    val door: DoorStatus? = null,
    val wibox: WiboxState? = null,
) {
    /** A call is active for anything the device does not report as idle. */
    val active: Boolean
        get() = call.isNotBlank() && call.lowercase() !in IDLE

    val ringing: Boolean
        get() = call.lowercase() == "ringing" || call.lowercase() == "ring"

    companion object {
        private val IDLE = setOf("idle", "unknown", "unavailable", "off", "")
    }
}

/** One event from `GET /api/alerts`, read from the doorbell alertStream. */
@Serializable
data class DoorbellAlert(
    val type: String = "",
    val state: String = "",
    val time: String = "",
    val major: Int = 0,
    val minor: Int = 0,
    val serial: Long = 0,
    val device: String = "",
    val text: String = "",
) {
    val access: Boolean get() = type == "AccessControllerEvent"

    /**
     * The station repeats `videoloss` with state "inactive" every few seconds
     * as a keep-alive: it means the video is fine, nothing happened (#65).
     */
    val heartbeat: Boolean get() = state.equals("inactive", ignoreCase = true)

    /**
     * A card the station refused (HCNetSDK access minors 6-9: no right, outside
     * its validity window, expired, unknown card).
     */
    val cardRejected: Boolean get() = access && major == 5 && minor in 6..9

    val motion: Boolean get() = type.equals("motiondetection", ignoreCase = true) || type.equals("VMD", ignoreCase = true)

    val person: Boolean get() = type.equals("humanDetection", ignoreCase = true) || type.equals("PeopleDetection", ignoreCase = true)

    /** A short line for the call screen: door actions, motion and the rest. */
    val label: String
        get() = when {
            access && major == 5 && minor == 21 -> "Puerta abierta"
            access && major == 5 && minor == 22 -> "Puerta cerrada"
            cardRejected -> "Tarjeta rechazada"
            access && major == 5 -> "Evento de puerta ($minor)"
            access && major == 1 -> "Alarma del timbre"
            access && major == 3 -> "Acceso al timbre"
            motion -> "Movimiento detectado"
            person -> "Persona detectada"
            type.equals("videoloss", ignoreCase = true) -> "Vídeo perdido"
            type.isNotBlank() -> type
            else -> "Evento"
        }

    /** HH:mm from the device timestamp, or the raw time when it is shorter. */
    val clock: String
        get() {
            val t = time.substringAfter('T')
            return if (t.length >= 5) t.substring(0, 5) else time
        }
}

@Serializable
data class AccessEvent(
    val major: Int = 0,
    val minor: Int = 0,
    val time: String = "",
    val doorNo: Int = 0,
    val cardNo: String = "",
    val name: String = "",
    val employeeNoString: String = "",
    val netUser: String = "",
    val remoteHostAddr: String = "",
    val serialNo: Long = 0,
    val pictureURL: String = "",
) {
    val title: String
        get() = when {
            name.isNotBlank() -> name
            cardNo.isNotBlank() -> "Tarjeta $cardNo"
            major == 5 && doorNo > 0 -> "Puerta $doorNo"
            major == 5 -> "Evento de puerta"
            major == 3 -> "Acceso web"
            else -> "Evento $major/$minor"
        }

    val detail: String
        get() = listOfNotNull(
            employeeNoString.takeIf { it.isNotBlank() }?.let { "Empleado $it" },
            remoteHostAddr.takeIf { it.isNotBlank() },
            "$major/$minor",
        ).joinToString(" · ")
}

@Serializable
data class AccessHistory(
    val total: Int = 0,
    val events: List<AccessEvent> = emptyList(),
)

enum class CallAction(val wire: String) {
    ANSWER("answer"),
    HANGUP("hangup"),
    REJECT("reject"),
    OPEN("open"),
    CLOSE("close"),
    ALWAYS_OPEN("alwaysOpen"),
    RESUME("resume"),
    /** Wi-Box: the server waits in the background for the doorbell to wake, then opens. */
    OPEN_WHEN_AWAKE("open_when_awake"),
    ;

    /**
     * Seconds to wait for the answer. Opening a Wi-Box may take the video
     * session and then the remote path: 28 s measured, up to 90 s allowed by
     * the server (#93). The rest answer at once.
     */
    val readTimeoutSeconds: Long get() = if (this == OPEN) 100 else 30
}

/** The outcome of the last open of a Wi-Box door. */
@Serializable
data class WiboxOpen(
    val at: String = "",
    val ok: Boolean = false,
    val error: String = "",
)

/**
 * Sleep and open state of a Fermax Wi-Box door. [awake] is the vendor cloud's
 * last check (it can lag minutes), [live] a video session up right now.
 */
@Serializable
data class WiboxState(
    val awake: Boolean = false,
    @SerialName("checked_at") val checkedAt: String = "",
    @SerialName("cloud_ok") val cloudOk: Boolean = false,
    val live: Boolean = false,
    val opening: Boolean = false,
    @SerialName("last_open") val lastOpen: WiboxOpen? = null,
    @SerialName("image_at") val imageAt: String = "",
)

/** A person enrolled on the door station, with the cards bound to them. */
@Serializable
data class StationPerson(
    val employeeNo: String = "",
    val name: String = "",
    val validFrom: String = "",
    val validTo: String = "",
    val limited: Boolean = false,
    val cards: List<String> = emptyList(),
) {
    /** "hasta 31/12/2026" for a time-limited person, blank otherwise. */
    val validity: String
        get() {
            if (!limited || validTo.length < 10) return ""
            val (y, m, d) = validTo.substring(0, 10).split('-').let {
                if (it.size == 3) Triple(it[0], it[1], it[2]) else return ""
            }
            return "hasta $d/$m/$y"
        }
}

@Serializable
data class StationPeople(val users: List<StationPerson> = emptyList())

@Serializable
data class MotionConfig(val enabled: Boolean = false, val sensitivity: Int = 2)

/** The station's own volumes, each 0-10: chime and prompts, while talking, microphone. */
@Serializable
data class StationAudio(val speaker: Int = 0, val talk: Int = 0, val microphone: Int = 0) {
    companion object {
        const val MAX = 10
    }
}

/** `GET /api/info`: backend version and, with a station, its model and firmware. */
@Serializable
data class ServerInfo(val version: String = "", val type: String = "", val model: String = "", val firmware: String = "")

/** Error body the backend returns: a sentence for people and a stable code. */
@Serializable
data class ApiError(val error: String = "", val code: String = "")

/** A card number is the key itself: show only its last four characters. */
fun maskCard(cardNo: String): String =
    if (cardNo.length <= 4) cardNo else "\u2022\u2022\u2022\u2022 " + cardNo.takeLast(4)
