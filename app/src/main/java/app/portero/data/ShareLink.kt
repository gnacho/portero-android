package app.portero.data

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * `portero://add?name=...&url=...&token=...`: how one phone hands a server to
 * another. Only the device token travels; the admin token never leaves the
 * phone it was typed on.
 */
object ShareLink {
    private const val PREFIX = "portero://add?"

    fun build(server: Server): String =
        PREFIX + listOf("name" to server.name, "url" to server.normalizedBase(), "token" to server.token)
            .joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }

    /**
     * The server to save for a link. A door already on this phone only takes the
     * new token and name: its admin token, plate and sound settings stay.
     */
    fun merge(existing: Server?, shared: Server): Server =
        existing?.copy(name = shared.name.ifBlank { existing.name }, token = shared.token) ?: shared

    /** The server a link describes, or null when it is not a usable portero link. */
    fun parse(link: String?): Server? {
        if (link == null || !link.startsWith(PREFIX)) return null
        val params = link.removePrefix(PREFIX).split('&').mapNotNull { pair ->
            val i = pair.indexOf('=')
            if (i <= 0) null else pair.substring(0, i) to runCatching { URLDecoder.decode(pair.substring(i + 1), "UTF-8") }.getOrNull()
        }.toMap()
        val url = params["url"]?.trim().orEmpty()
        val token = params["token"]?.trim().orEmpty()
        val scheme = runCatching { URI(url).scheme?.lowercase() }.getOrNull()
        val host = runCatching { URI(url).host }.getOrNull()
        if ((scheme != "https" && scheme != "http") || host.isNullOrBlank() || token.isBlank()) return null
        return Server(name = params["name"]?.trim().orEmpty().take(40), baseUrl = url, token = token)
    }
}
