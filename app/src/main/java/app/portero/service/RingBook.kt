package app.portero.service

import app.portero.data.CallEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The doors ringing right now, in the order they started. Pure logic so it can
 * be tested without an Android runtime; [CallService] owns the only instance.
 *
 * A test ring ("Probar el timbre") lives here too, marked as simulated: the
 * doorbell keeps reporting idle during a test, and that must not end it.
 */
class RingBook {

    enum class Change {
        /** The first door started ringing: tone, full-screen call. */
        FIRST,
        /** Another door rings while one already does: a quieter notice. */
        ANOTHER,
        /** One door stopped, others still ring. */
        ENDED,
        /** The last ringing door stopped: silence. */
        LAST_ENDED,
        NONE,
    }

    /** Base URL to "simulated". */
    private val order = LinkedHashMap<String, Boolean>()

    val doors: List<String> get() = order.keys.toList()
    val simulated: Set<String> get() = order.filterValues { it }.keys

    fun contains(from: String) = from in order

    /**
     * @param event the state just received
     * @param from the server that sent it, normalised
     */
    fun onEvent(event: CallEvent, from: String): Change = when {
        // A real ring during a test of the same door simply becomes real.
        event.ringing -> if (from in order) {
            order[from] = false
            Change.NONE
        } else {
            add(from, simulated = false)
        }
        // Anything that is not ringing ends that door's call, including onCall:
        // it may have been answered from the web UI or the indoor monitor.
        order[from] == false -> remove(from)
        else -> Change.NONE
    }

    fun startTest(from: String): Change = if (from in order) Change.NONE else add(from, simulated = true)

    fun remove(from: String): Change {
        if (order.remove(from) == null) return Change.NONE
        return if (order.isEmpty()) Change.LAST_ENDED else Change.ENDED
    }

    fun clear(): Change {
        if (order.isEmpty()) return Change.NONE
        order.clear()
        return Change.LAST_ENDED
    }

    private fun add(from: String, simulated: Boolean): Change {
        val first = order.isEmpty()
        order[from] = simulated
        return if (first) Change.FIRST else Change.ANOTHER
    }
}

/** What the call screens need to know about [RingBook], published by the service. */
object Ringing {
    data class Snapshot(val doors: List<String> = emptyList(), val simulated: Set<String> = emptySet())

    private val mutable = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = mutable.asStateFlow()

    internal fun publish(book: RingBook) {
        mutable.value = Snapshot(book.doors, book.simulated)
    }
}
