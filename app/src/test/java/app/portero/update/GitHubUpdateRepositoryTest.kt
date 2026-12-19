package app.portero.update

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class FakeUpdateStore(private var state: UpdateState = UpdateState()) : UpdateStore {
    override suspend fun read(): UpdateState = state
    override suspend fun write(state: UpdateState) {
        this.state = state
    }
}

class GitHubUpdateRepositoryTest {

    private val newer = AppRelease(
        version = "v0.3.1",
        url = "https://github.com/gnacho/portero-android/releases/tag/v0.3.1",
        notes = "What changed",
        apk = ReleaseApk("https://github.com/gnacho/portero-android/releases/download/v0.3.1/a.apk", 10, "a".repeat(64)),
    )
    private val older = AppRelease("v0.2.0", "u")

    @Test
    fun `offers the newest release above the installed version`() = runTest {
        val repo = GitHubUpdateRepository({ listOf(newer, older) }, FakeUpdateStore()) { 1000 }
        val update = repo.availableUpdate("0.3.0")
        assertEquals("v0.3.1", update?.latest?.version)
        assertEquals(1, update?.releases?.size)
    }

    @Test
    fun `offers nothing when the installed version is the newest`() = runTest {
        val repo = GitHubUpdateRepository({ listOf(newer) }, FakeUpdateStore()) { 1000 }
        assertNull(repo.availableUpdate("0.3.1"))
    }

    @Test
    fun `asks github once a day and uses what it kept in between`() = runTest {
        var calls = 0
        var now = 1_000_000L
        val store = FakeUpdateStore()
        val repo = GitHubUpdateRepository({ calls++; listOf(newer) }, store) { now }

        assertEquals("v0.3.1", repo.availableUpdate("0.3.0")?.latest?.version)
        now += 60 * 60 * 1000
        assertEquals("v0.3.1", repo.availableUpdate("0.3.0")?.latest?.version)
        assertEquals(1, calls)

        now += GitHubUpdateRepository.CHECK_INTERVAL_MS
        assertEquals("v0.3.1", repo.availableUpdate("0.3.0")?.latest?.version)
        assertEquals(2, calls)
    }

    @Test
    fun `a check that fails is retried at the next start`() = runTest {
        var fail = true
        var calls = 0
        val repo = GitHubUpdateRepository(
            {
                calls++
                if (fail) throw IOException("offline") else listOf(newer)
            },
            FakeUpdateStore(),
        ) { 1000 }

        assertNull(repo.availableUpdate("0.3.0"))
        fail = false
        assertEquals("v0.3.1", repo.availableUpdate("0.3.0")?.latest?.version)
        assertEquals(2, calls)
    }

    @Test
    fun `an offline start answers with the release kept by the last check`() = runTest {
        var fail = false
        val store = FakeUpdateStore()
        var now = 1_000L
        val repo = GitHubUpdateRepository(
            { if (fail) throw IOException("offline") else listOf(newer) },
            store,
        ) { now }

        repo.availableUpdate("0.3.0")
        fail = true
        now += GitHubUpdateRepository.CHECK_INTERVAL_MS + 1
        assertEquals("v0.3.1", repo.availableUpdate("0.3.0")?.latest?.version)
    }

    @Test
    fun `a skipped version is not announced again`() = runTest {
        val store = FakeUpdateStore()
        val repo = GitHubUpdateRepository({ listOf(newer) }, store) { 1000 }
        repo.skip(newer)
        assertNull(repo.availableUpdate("0.3.0"))
    }

    @Test
    fun `a release newer than the skipped one is announced`() = runTest {
        val newest = AppRelease("v0.4.0", "u")
        val store = FakeUpdateStore()
        val repo = GitHubUpdateRepository({ listOf(newest, newer) }, store) { 1000 }
        repo.skip(newer)
        assertEquals("v0.4.0", repo.availableUpdate("0.3.0")?.latest?.version)
    }

    @Test
    fun `check for updates offers a skipped version again`() = runTest {
        val store = FakeUpdateStore()
        val repo = GitHubUpdateRepository({ listOf(newer) }, store) { 1000 }
        repo.skip(newer)
        assertEquals("v0.3.1", repo.checkNow("0.3.0").getOrNull()?.latest?.version)
    }

    @Test
    fun `github is not asked again while its hourly limit lasts`() = runTest {
        var calls = 0
        var now = 1_000L
        val store = FakeUpdateStore()
        val repo = GitHubUpdateRepository(
            {
                calls++
                throw GitHubRateLimitException(now + 30 * 60 * 1000)
            },
            store,
        ) { now }

        assertTrue(repo.checkNow("0.3.0").isFailure)
        assertEquals(1, calls)

        val second = repo.checkNow("0.3.0")
        assertTrue(second.exceptionOrNull() is GitHubRateLimitException)
        assertEquals(1, calls)

        assertNull(repo.availableUpdate("0.3.0"))
        assertEquals(1, calls)

        now += 31 * 60 * 1000
        repo.checkNow("0.3.0")
        assertEquals(2, calls)
    }

    @Test
    fun `a limit further ahead than the cap is cut to an hour`() = runTest {
        var now = 1_000L
        val store = FakeUpdateStore()
        var calls = 0
        val repo = GitHubUpdateRepository(
            {
                calls++
                throw GitHubRateLimitException(now + 10L * 24 * 60 * 60 * 1000)
            },
            store,
        ) { now }

        repo.checkNow("0.3.0")
        now += GitHubUpdateRepository.RATE_LIMIT_FALLBACK_MS + 1
        repo.checkNow("0.3.0")
        assertEquals(2, calls)
    }

    @Test
    fun `a local build never asks github`() = runTest {
        var calls = 0
        val repo = GitHubUpdateRepository({ calls++; listOf(newer) }, FakeUpdateStore()) { 1000 }
        assertNull(repo.availableUpdate("debug"))
        assertNull(repo.checkNow("debug").getOrNull())
        assertEquals(0, calls)
    }

    @Test
    fun `what was kept survives a restart of the app`() = runTest {
        val store = FakeUpdateStore()
        var now = 1_000L
        GitHubUpdateRepository({ listOf(newer) }, store) { now }.availableUpdate("0.3.0")

        // A new instance, as after a restart, with GitHub unreachable.
        val restarted = GitHubUpdateRepository({ throw IOException("offline") }, store) { now }
        val update = restarted.availableUpdate("0.3.0")
        assertEquals("v0.3.1", update?.latest?.version)
        assertEquals("a".repeat(64), update?.latest?.apk?.sha256)
    }
}
