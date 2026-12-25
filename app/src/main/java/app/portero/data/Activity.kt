package app.portero.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

enum class ActivityKind { MISSED_CALL, CALL, OPENED, CARD, CARD_REJECTED, MOTION, PERSON }

/** One line of Activity, from any door. [door] is the server's normalized base. */
data class ActivityItem(
    val door: String,
    val at: Long,
    val kind: ActivityKind,
    val text: String = "",
)

/** Something only this phone saw: a ring, or a motion alert. Kept on the phone. */
@Serializable
data class LocalEvent(
    val door: String,
    val at: Long,
    val kind: String,
)

object ActivityFeed {
    // HCNetSDK access minors (major 5): 1 valid card, 6-9 refused card, 21 lock
    // released. The station logs each opening as 214, 25, 21, then 22 when it
    // locks again and 92 after that; only 21 becomes a line.
    private const val MINOR_CARD_OK = 1
    private val MINOR_CARD_REFUSED = 6..9
    private const val MINOR_UNLOCKED = 21

    /** The station's access log (major 5) as Activity lines. */
    fun fromAccess(door: String, events: List<AccessEvent>, zone: ZoneId = ZoneId.systemDefault()): List<ActivityItem> =
        events.mapNotNull { e ->
            val at = parseTime(e.time, zone) ?: return@mapNotNull null
            when {
                e.major != 5 -> null
                e.minor == MINOR_UNLOCKED -> ActivityItem(door, at, ActivityKind.OPENED)
                e.minor == MINOR_CARD_OK -> ActivityItem(door, at, ActivityKind.CARD, cardOwner(e))
                e.minor in MINOR_CARD_REFUSED -> ActivityItem(door, at, ActivityKind.CARD_REJECTED, cardOwner(e))
                else -> null
            }
        }

    fun fromLocal(events: List<LocalEvent>): List<ActivityItem> = events.mapNotNull { e ->
        val kind = when (e.kind) {
            LocalKinds.RING -> ActivityKind.MISSED_CALL
            LocalKinds.ANSWERED -> ActivityKind.CALL
            LocalKinds.MOTION -> ActivityKind.MOTION
            LocalKinds.PERSON -> ActivityKind.PERSON
            else -> return@mapNotNull null
        }
        ActivityItem(e.door, e.at, kind)
    }

    /** Newest first, split by local day, newest day first. */
    fun byDay(items: List<ActivityItem>, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, List<ActivityItem>>> =
        items.sortedByDescending { it.at }
            .groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }
            .toList()

    private fun cardOwner(e: AccessEvent): String = when {
        e.name.isNotBlank() -> e.name
        e.cardNo.isNotBlank() -> "···· " + e.cardNo.takeLast(4)
        else -> ""
    }

    /** "2026-12-25 16:47:07" (station time, read in the phone's zone) or ISO with an offset. */
    fun parseTime(raw: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val iso = raw.trim().replace(' ', 'T')
        return runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
    }
}

object LocalKinds {
    const val RING = "ring"
    const val ANSWERED = "answered"
    const val MOTION = "motion"
    const val PERSON = "person"
}

/** Rings and motion seen by this phone, newest first, in a small file. */
object ActivityLog {
    private const val MAX = 300
    private const val ANSWER_WINDOW_MS = 3 * 60_000L
    private val json = Json { ignoreUnknownKeys = true }
    private var file: File? = null
    private val entries = MutableStateFlow<List<LocalEvent>>(emptyList())
    val state: StateFlow<List<LocalEvent>> = entries.asStateFlow()

    fun init(context: Context) {
        val f = File(context.filesDir, "activity.json")
        file = f
        entries.value = runCatching { json.decodeFromString<List<LocalEvent>>(f.readText()) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun add(door: String, kind: String, at: Long = System.currentTimeMillis()) {
        save((listOf(LocalEvent(door, at, kind)) + entries.value).take(MAX))
    }

    /** The latest ring of [door] was answered on this phone. */
    @Synchronized
    fun markAnswered(door: String, now: Long = System.currentTimeMillis()) {
        val list = entries.value
        val i = list.indexOfFirst { it.door == door && it.kind == LocalKinds.RING && now - it.at <= ANSWER_WINDOW_MS }
        if (i < 0) return
        save(list.toMutableList().also { it[i] = it[i].copy(kind = LocalKinds.ANSWERED) })
    }

    private fun save(list: List<LocalEvent>) {
        entries.value = list
        file?.let { f -> runCatching { f.writeText(json.encodeToString(list)) } }
    }
}
