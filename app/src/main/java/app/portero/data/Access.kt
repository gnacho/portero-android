package app.portero.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * One token the backend accepts, as `GET /api/tokens` lists it. Tokens from
 * the server environment (`source` "env") are read only. [token] only comes
 * back once, in the answer to creating it.
 */
@Serializable
data class AccessToken(
    val id: String = "",
    val name: String = "",
    val scope: String = SCOPE_FULL,
    val admin: Boolean = false,
    val source: String = "managed",
    @SerialName("read_only") val readOnly: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("expires_at") val expiresAt: String = "",
    val expired: Boolean = false,
    @SerialName("last_used_at") val lastUsedAt: String = "",
    @SerialName("last_ip") val lastIp: String = "",
    val token: String = "",
) {
    val limited: Boolean get() = scope == SCOPE_OPEN

    /** Configured on the server: listed, never changed from the phone. */
    val fixed: Boolean get() = readOnly || source == "env"
}

/** `store` false: the server has nowhere to keep tokens it would create. */
@Serializable
data class AccessTokens(
    val store: Boolean = false,
    val tokens: List<AccessToken> = emptyList(),
)

const val SCOPE_FULL = "full"
const val SCOPE_OPEN = "open"

/** How long a new access lasts, as the "Nuevo acceso" form offers it. */
enum class AccessExpiry {
    NEVER, DAY, WEEK, MONTH;

    /** The `expires_at` to send, RFC 3339 in UTC to the second; null for no expiry. */
    fun expiresAt(now: Instant, zone: ZoneId = ZoneId.systemDefault()): String? {
        val at = when (this) {
            NEVER -> return null
            DAY -> now.plus(1, ChronoUnit.DAYS)
            WEEK -> now.plus(7, ChronoUnit.DAYS)
            MONTH -> now.atZone(zone).plusMonths(1).toInstant()
        }
        return at.truncatedTo(ChronoUnit.SECONDS).toString()
    }
}

/** When an access stops working, ready to be put into words. */
sealed interface ExpiryState {
    data object Never : ExpiryState
    data object Expired : ExpiryState
    data class Until(val day: String) : ExpiryState
}

/** When an access was last used, ready to be put into words. */
sealed interface LastUse {
    data object Never : LastUse
    data object JustNow : LastUse
    data class Minutes(val n: Long) : LastUse
    data class Hours(val n: Long) : LastUse
    data class Days(val n: Long) : LastUse
    data class On(val day: String) : LastUse
}

object AccessFormat {
    const val NAME_MAX = 64

    /** The app speaks Spanish only: a day inside one of its sentences reads in Spanish too. */
    val LOCALE: Locale = Locale.forLanguageTag("es-ES")

    fun validName(name: String): Boolean = name.trim().length in 1..NAME_MAX

    private fun instant(iso: String): Instant? =
        if (iso.isBlank()) null else runCatching { Instant.parse(iso) }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(iso).toInstant() }.getOrNull()

    private fun day(at: Instant, zone: ZoneId, locale: Locale): String =
        DateTimeFormatter.ofPattern("d MMM", locale).withZone(zone).format(at).trimEnd('.')

    fun expiry(token: AccessToken, now: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = LOCALE): ExpiryState {
        val at = instant(token.expiresAt)
        if (token.expired || (at != null && !at.isAfter(now))) return ExpiryState.Expired
        return if (at == null) ExpiryState.Never else ExpiryState.Until(day(at, zone, locale))
    }

    fun lastUse(token: AccessToken, now: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = LOCALE): LastUse {
        val at = instant(token.lastUsedAt) ?: return LastUse.Never
        val ago = Duration.between(at, now)
        return when {
            ago.toMinutes() < 1 -> LastUse.JustNow
            ago.toHours() < 1 -> LastUse.Minutes(ago.toMinutes())
            ago.toDays() < 1 -> LastUse.Hours(ago.toHours())
            ago.toDays() < 30 -> LastUse.Days(ago.toDays())
            else -> LastUse.On(day(at, zone, locale))
        }
    }

    /** Environment tokens first, as the server keeps them, then the newest managed ones. */
    fun sorted(tokens: List<AccessToken>): List<AccessToken> =
        tokens.filter { it.fixed } + tokens.filterNot { it.fixed }.sortedByDescending { it.createdAt }
}
