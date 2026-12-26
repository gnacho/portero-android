package app.portero

import app.portero.data.AccessExpiry
import app.portero.data.AccessFormat
import app.portero.data.AccessToken
import app.portero.data.AccessTokens
import app.portero.data.DoorCapabilities
import app.portero.data.ExpiryState
import app.portero.data.LastUse
import app.portero.data.Server
import app.portero.data.ShareLink
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class AccessModelsTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val now = Instant.parse("2026-12-26T10:00:00Z")
    private val madrid = ZoneId.of("Europe/Madrid")
    private val es = Locale.forLanguageTag("es-ES")

    @Test
    fun tokensDecodeWithOptionalFields() {
        val list = json.decodeFromString<AccessTokens>(
            """{"store":true,"tokens":[
            {"id":"env-1","name":"Administración","scope":"full","admin":true,"source":"env","read_only":true,"expired":false},
            {"id":"a1b2","name":"Limpieza","scope":"open","admin":false,"source":"managed","read_only":false,
             "created_at":"2026-12-20T08:00:00Z","expires_at":"2026-12-27T08:00:00Z","expired":false,
             "last_used_at":"2026-12-26T07:00:00Z","last_ip":"203.0.113.7","future":1}]}""",
        )
        assertTrue(list.store)
        val (env, managed) = list.tokens
        assertTrue(env.fixed)
        assertTrue(env.admin)
        assertEquals("", env.expiresAt)
        assertFalse(managed.fixed)
        assertTrue(managed.limited)
        assertEquals("203.0.113.7", managed.lastIp)
        assertEquals("", managed.token)
    }

    @Test
    fun createdTokenCarriesTheSecretOnce() {
        val created = json.decodeFromString<AccessToken>(
            """{"id":"x","name":"Ana","scope":"open","source":"managed","expired":false,"token":"abc"}""",
        )
        assertEquals("abc", created.token)
        val link = ShareLink.build(Server("Casa", "https://p.example", "device").copy(token = created.token))
        assertEquals("abc", ShareLink.parse(link)?.token)
    }

    @Test
    fun storeMissingMeansNoStore() {
        assertFalse(json.decodeFromString<AccessTokens>("""{"tokens":[]}""").store)
    }

    @Test
    fun expiryOptionsBecomeRfc3339() {
        assertNull(AccessExpiry.NEVER.expiresAt(now, madrid))
        assertEquals("2026-12-27T10:00:00Z", AccessExpiry.DAY.expiresAt(now, madrid))
        assertEquals("2027-01-02T10:00:00Z", AccessExpiry.WEEK.expiresAt(now, madrid))
        assertEquals("2027-01-26T10:00:00Z", AccessExpiry.MONTH.expiresAt(now, madrid))
        // Whole seconds: nothing fractional goes to the server.
        assertEquals("2026-12-27T10:00:00Z", AccessExpiry.DAY.expiresAt(Instant.parse("2026-12-26T10:00:00.789Z"), madrid))
    }

    @Test
    fun monthFollowsTheCalendar() {
        assertEquals("2027-02-28T10:00:00Z", AccessExpiry.MONTH.expiresAt(Instant.parse("2027-01-31T10:00:00Z"), ZoneId.of("UTC")))
    }

    @Test
    fun expiryStates() {
        val base = AccessToken(id = "a", name = "A")
        assertEquals(ExpiryState.Never, AccessFormat.expiry(base, now, madrid, es))
        assertEquals(ExpiryState.Until("3 ene"), AccessFormat.expiry(base.copy(expiresAt = "2027-01-03T08:00:00Z"), now, madrid, es))
        assertEquals(ExpiryState.Expired, AccessFormat.expiry(base.copy(expiresAt = "2026-12-25T08:00:00Z"), now, madrid, es))
        assertEquals(ExpiryState.Expired, AccessFormat.expiry(base.copy(expired = true), now, madrid, es))
        // An offset other than Z still reads.
        assertEquals(ExpiryState.Until("27 dic"), AccessFormat.expiry(base.copy(expiresAt = "2026-12-27T09:00:00+01:00"), now, madrid, es))
    }

    @Test
    fun lastUseIsRelative() {
        val t = AccessToken(id = "a")
        assertEquals(LastUse.Never, AccessFormat.lastUse(t, now, madrid, es))
        assertEquals(LastUse.Never, AccessFormat.lastUse(t.copy(lastUsedAt = "rubbish"), now, madrid, es))
        assertEquals(LastUse.JustNow, AccessFormat.lastUse(t.copy(lastUsedAt = "2026-12-26T09:59:30Z"), now, madrid, es))
        assertEquals(LastUse.Minutes(12), AccessFormat.lastUse(t.copy(lastUsedAt = "2026-12-26T09:48:00Z"), now, madrid, es))
        assertEquals(LastUse.Hours(3), AccessFormat.lastUse(t.copy(lastUsedAt = "2026-12-26T07:00:00Z"), now, madrid, es))
        assertEquals(LastUse.Days(2), AccessFormat.lastUse(t.copy(lastUsedAt = "2026-12-24T09:00:00Z"), now, madrid, es))
        assertEquals(LastUse.On("1 oct"), AccessFormat.lastUse(t.copy(lastUsedAt = "2026-10-01T09:00:00Z"), now, madrid, es))
    }

    @Test
    fun namesAreOneToSixtyFour() {
        assertFalse(AccessFormat.validName("   "))
        assertTrue(AccessFormat.validName(" Ana "))
        assertTrue(AccessFormat.validName("x".repeat(64)))
        assertFalse(AccessFormat.validName("x".repeat(65)))
    }

    @Test
    fun environmentFirstThenNewest() {
        val sorted = AccessFormat.sorted(
            listOf(
                AccessToken(id = "old", createdAt = "2026-12-01T00:00:00Z"),
                AccessToken(id = "env-1", source = "env", readOnly = true),
                AccessToken(id = "new", createdAt = "2026-12-20T00:00:00Z"),
            ),
        )
        assertEquals(listOf("env-1", "new", "old"), sorted.map { it.id })
    }

    @Test
    fun openScopeKeepsOnlyOpening() {
        val caps = json.decodeFromString<DoorCapabilities>(
            """{"type":"hikvision","capabilities":["ring","open","door_state","wake"],"admin":false,"scope":"open"}""",
        )
        assertTrue(caps.limited)
        assertTrue(caps.has(DoorCapabilities.OPEN))
        assertFalse(caps.canTalk)
        assertFalse(caps.hasHistory)
        // Even a server that listed more would not get video or talk from the app.
        val loose = caps.copy(capabilities = DoorCapabilities.ALL)
        assertFalse(loose.has(DoorCapabilities.VIDEO))
        assertFalse(loose.canTalk)
        assertFalse(loose.hasHistory)
        assertTrue(loose.has(DoorCapabilities.DOOR_STATE))
    }

    @Test
    fun scopeDefaultsToFull() {
        val caps = json.decodeFromString<DoorCapabilities>("""{"type":"hikvision","capabilities":["talk","history"]}""")
        assertFalse(caps.limited)
        assertTrue(caps.canTalk)
        assertTrue(DoorCapabilities.defaults(Server("Casa", "https://p.example", "t")).has(DoorCapabilities.VIDEO))
    }
}
