package app.portero.data

import kotlinx.serialization.Serializable
import java.util.UUID

/** A short message the door plays for the visitor (#60). */
@Serializable
data class QuickReply(
    val id: String = "",
    val text: String = "",
)

object QuickReplies {
    const val MAX = 6

    /** Long enough for a sentence, short enough to fit in a few seconds of voice. */
    const val MAX_TEXT = 80

    val DEFAULTS = listOf(
        QuickReply("default-coming", "Ahora voy"),
        QuickReply("default-mailbox", "Déjelo en el buzón, por favor"),
        QuickReply("default-busy", "Ahora no puedo atender"),
    )

    /** Blank texts out, the rest trimmed and capped, at most [MAX]. */
    fun clean(replies: List<QuickReply>): List<QuickReply> = replies
        .map { it.copy(text = it.text.trim().take(MAX_TEXT)) }
        .filter { it.text.isNotBlank() && it.id.isNotBlank() }
        .distinctBy { it.id }
        .take(MAX)

    fun add(replies: List<QuickReply>, text: String, id: String = UUID.randomUUID().toString()): List<QuickReply> =
        if (replies.size >= MAX || text.isBlank()) replies else clean(replies + QuickReply(id, text))

    fun edit(replies: List<QuickReply>, id: String, text: String): List<QuickReply> =
        clean(replies.map { if (it.id == id) it.copy(text = text) else it })

    fun remove(replies: List<QuickReply>, id: String): List<QuickReply> = replies.filterNot { it.id == id }
}
