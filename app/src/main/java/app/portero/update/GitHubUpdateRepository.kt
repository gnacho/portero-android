package app.portero.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** What the app remembers between checks. */
data class UpdateState(
    /** When GitHub was last asked and answered, in epoch milliseconds; 0 when never. */
    val checkedAt: Long = 0,
    /** When GitHub accepts requests again after refusing one; 0 when it is not refusing. */
    val retryAt: Long = 0,
    /** The version the user chose to skip, along with anything older. */
    val skipped: String? = null,
    /** The releases the last check found, as [GitHubUpdateRepository] keeps them. */
    val releases: String? = null,
)

/** Where [UpdateState] is kept. */
interface UpdateStore {
    suspend fun read(): UpdateState
    suspend fun write(state: UpdateState)
}

/**
 * Asks [fetchReleases] at most once every [CHECK_INTERVAL_MS] and keeps what it found in [store],
 * so a start without network still knows about the last release seen. A check that fails is not
 * counted as the day's check, and while GitHub's hourly limit lasts nothing is asked again.
 */
class GitHubUpdateRepository(
    private val fetchReleases: suspend () -> List<AppRelease>,
    private val store: UpdateStore,
    private val now: () -> Long = { System.currentTimeMillis() },
) : UpdateRepository {

    private val mutex = Mutex()

    override suspend fun availableUpdate(installedVersion: String): AppUpdate? = mutex.withLock {
        // A build without a release version (a local or CI build) never looks for updates.
        if (AppVersion.parse(installedVersion) == null) return null
        val state = store.read()
        val known = if (checkDue(state) && !rateLimited(state)) check(state) else stored(state)
        val newer = newer(known, installedVersion)
        val latest = newer.firstOrNull()?.takeUnless { isSkipped(state, it) } ?: return null
        AppUpdate(latest, newer)
    }

    override suspend fun checkNow(installedVersion: String): Result<AppUpdate?> = mutex.withLock {
        if (AppVersion.parse(installedVersion) == null) return Result.success(null)
        val state = store.read()
        // Asked again before GitHub accepts requests: its limit still stands.
        if (rateLimited(state)) return Result.failure(GitHubRateLimitException(state.retryAt))
        val releases = try {
            fetchReleases()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.write(state.copy(retryAt = retryAtAfter(e, state)))
            return Result.failure(e)
        }
        save(state, releases)
        // A skipped version is offered again here: the user asked for the check.
        val newer = newer(releases, installedVersion)
        Result.success(newer.firstOrNull()?.let { AppUpdate(it, newer) })
    }

    override suspend fun skip(release: AppRelease) = mutex.withLock {
        store.write(store.read().copy(skipped = release.version))
    }

    private suspend fun check(state: UpdateState): List<AppRelease> {
        val releases = try {
            fetchReleases()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.write(state.copy(retryAt = retryAtAfter(e, state)))
            return stored(state)
        }
        save(state, releases)
        return releases
    }

    private suspend fun save(state: UpdateState, releases: List<AppRelease>) {
        store.write(
            state.copy(
                checkedAt = now(),
                retryAt = 0,
                releases = encode(releases),
            ),
        )
    }

    private fun newer(releases: List<AppRelease>, installedVersion: String): List<AppRelease> =
        releases
            .filter { AppVersion.isUpdate(it.version, installedVersion) }
            .sortedByDescending { AppVersion.parse(it.version) }

    private fun checkDue(state: UpdateState): Boolean {
        if (state.checkedAt == 0L) return true
        val elapsed = now() - state.checkedAt
        // A clock moved back counts as due rather than postponing checks for good.
        return elapsed !in 0 until CHECK_INTERVAL_MS
    }

    private fun rateLimited(state: UpdateState): Boolean = now() < state.retryAt

    /**
     * When GitHub accepts requests again after [e]. A time further than [RATE_LIMIT_CAP_MS] ahead
     * (a bad header or a clock moved back) is cut to [RATE_LIMIT_FALLBACK_MS] from now, and a
     * plain network failure does not block the next check at all.
     */
    private fun retryAtAfter(e: Exception, state: UpdateState): Long {
        if (e !is GitHubRateLimitException) return state.retryAt
        val asked = e.retryAtMillis
        return if (asked == null || asked - now() > RATE_LIMIT_CAP_MS) {
            now() + RATE_LIMIT_FALLBACK_MS
        } else {
            asked
        }
    }

    private fun isSkipped(state: UpdateState, release: AppRelease): Boolean {
        val skipped = state.skipped?.let { AppVersion.parse(it) } ?: return false
        return AppVersion.parse(release.version)?.let { it <= skipped } ?: false
    }

    private fun stored(state: UpdateState): List<AppRelease> {
        val text = state.releases ?: return emptyList()
        return try {
            json.decodeFromString(StoredReleases, text).map {
                AppRelease(
                    it.version,
                    it.url,
                    it.notes,
                    it.publishedAt,
                    it.apk?.let { apk -> ReleaseApk(apk.url, apk.size, apk.sha256) },
                )
            }
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun encode(releases: List<AppRelease>): String? {
        if (releases.isEmpty()) return null
        val stored = releases.map {
            StoredRelease(
                it.version,
                it.url,
                it.notes,
                it.publishedAt,
                it.apk?.let { apk -> StoredApk(apk.url, apk.size, apk.sha256) },
            )
        }
        return json.encodeToString(StoredReleases, stored)
    }

    @Serializable
    private class StoredRelease(
        val version: String,
        val url: String,
        val notes: String = "",
        val publishedAt: Long? = null,
        val apk: StoredApk? = null,
    )

    @Serializable
    private class StoredApk(val url: String, val size: Long, val sha256: String? = null)

    companion object {
        const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

        /** How long a refused request blocks checks when GitHub does not say when it is over. */
        const val RATE_LIMIT_FALLBACK_MS = 60L * 60 * 1000

        /** A limit further ahead than this is not believed. */
        const val RATE_LIMIT_CAP_MS = 2L * 60 * 60 * 1000

        private val json = Json { ignoreUnknownKeys = true }
        private val StoredReleases = ListSerializer(StoredRelease.serializer())
    }
}
