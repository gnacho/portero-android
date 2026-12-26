package app.portero.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private val release = AppRelease(
    version = "v0.3.1",
    url = "https://github.com/gnacho/portero-android/releases/tag/v0.3.1",
    notes = "What changed",
    apk = ReleaseApk(
        "https://github.com/gnacho/portero-android/releases/download/v0.3.1/a.apk",
        1000,
        "a".repeat(64),
    ),
)

private class FakeUpdateRepository(
    var update: AppUpdate? = AppUpdate(release),
    var checkResult: Result<AppUpdate?> = Result.success(AppUpdate(release)),
) : UpdateRepository {
    var skipped: AppRelease? = null
    override suspend fun availableUpdate(installedVersion: String): AppUpdate? = update
    override suspend fun checkNow(installedVersion: String): Result<AppUpdate?> = checkResult
    override suspend fun skip(release: AppRelease) {
        skipped = release
    }
}

private class FakeInstaller(
    var allowed: Boolean = true,
    var kept: DownloadedUpdate? = null,
    var failDownload: Boolean = false,
) : UpdateInstaller {
    var installed: String? = null
    var settingsOpened = false
    var deleted = false

    override fun canInstall(): Boolean = allowed
    override fun openInstallSettings() {
        settingsOpened = true
    }

    override fun download(release: AppRelease): Flow<UpdateDownloadProgress> = flow {
        emit(UpdateDownloadProgress.Progress(500, 1000))
        if (failDownload) throw IOException("The APK does not match its checksum")
        kept = DownloadedUpdate(release.version, 1000)
        emit(UpdateDownloadProgress.Done)
    }

    override fun install(version: String) {
        installed = version
    }

    override fun downloaded(): DownloadedUpdate? = kept

    override fun deleteDownloaded() {
        kept = null
        deleted = true
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateViewModelTest {

    private fun viewModel(
        repository: FakeUpdateRepository = FakeUpdateRepository(),
        installer: FakeInstaller = FakeInstaller(),
        installedVersion: String = "0.3.0",
    ) = UpdateViewModel(repository, installer, installedVersion)

    @Test
    fun `the check on start announces the release`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val vm = viewModel()
            vm.checkOnStart()
            advanceUntilIdle()
            assertEquals("v0.3.1", vm.state.value.update?.latest?.version)
            assertFalse(vm.state.value.announced)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `being up to date is reported once`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val vm = viewModel(FakeUpdateRepository(update = null, checkResult = Result.success(null)))
            vm.checkNow()
            advanceUntilIdle()
            assertEquals(UpdateMessage.UpToDate, vm.state.value.message)
            assertFalse(vm.state.value.checking)
            vm.messageShown()
            assertNull(vm.state.value.message)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `a refused check reports the limit with its time`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeUpdateRepository(
                checkResult = Result.failure(GitHubRateLimitException(4242)),
            )
            val vm = viewModel(repository)
            vm.checkNow()
            advanceUntilIdle()
            assertEquals(UpdateMessage.RateLimited(4242), vm.state.value.message)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `a check that cannot reach github is reported`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val vm = viewModel(FakeUpdateRepository(checkResult = Result.failure(IOException())))
            vm.checkNow()
            advanceUntilIdle()
            assertEquals(UpdateMessage.CheckFailed, vm.state.value.message)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `a download that finishes leaves the update ready to install`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val installer = FakeInstaller()
            val vm = viewModel(installer = installer)
            vm.checkOnStart()
            advanceUntilIdle()
            vm.download()
            advanceUntilIdle()
            assertEquals("v0.3.1", vm.state.value.ready)
            assertNull(vm.state.value.download)
            // The installer opens by itself once the APK is verified.
            assertEquals("v0.3.1", installer.installed)
            installer.installed = null
            vm.install()
            assertEquals("v0.3.1", installer.installed)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `a download that fails is reported and leaves no file`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val installer = FakeInstaller(failDownload = true)
            val vm = viewModel(installer = installer)
            vm.checkOnStart()
            advanceUntilIdle()
            vm.download()
            advanceUntilIdle()
            assertEquals(UpdateMessage.DownloadFailed, vm.state.value.message)
            assertNull(vm.state.value.ready)
            assertTrue(installer.deleted)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `without the install permission the download asks for it first`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val installer = FakeInstaller(allowed = false)
            val vm = viewModel(installer = installer)
            vm.checkOnStart()
            advanceUntilIdle()
            vm.download()
            advanceUntilIdle()
            assertTrue(vm.state.value.needsInstallPermission)
            assertNull(vm.state.value.download)
            vm.openInstallSettings()
            assertTrue(installer.settingsOpened)
            assertFalse(vm.state.value.needsInstallPermission)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `coming back with the permission granted resumes the download and installs`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val installer = FakeInstaller(allowed = false)
            val vm = viewModel(installer = installer)
            vm.checkOnStart()
            advanceUntilIdle()
            vm.download()
            vm.openInstallSettings()
            // Back without allowing it: nothing happens.
            vm.onAppResumed()
            advanceUntilIdle()
            assertNull(vm.state.value.ready)
            installer.allowed = true
            vm.onAppResumed()
            advanceUntilIdle()
            assertEquals("v0.3.1", vm.state.value.ready)
            assertEquals("v0.3.1", installer.installed)
            // Only once: a later resume does not download again.
            installer.installed = null
            vm.onAppResumed()
            advanceUntilIdle()
            assertNull(installer.installed)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `cancelling the permission dialog does not resume later`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val installer = FakeInstaller(allowed = false)
            val vm = viewModel(installer = installer)
            vm.checkOnStart()
            advanceUntilIdle()
            vm.download()
            vm.installPermissionHandled()
            installer.allowed = true
            vm.onAppResumed()
            advanceUntilIdle()
            assertNull(vm.state.value.ready)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `skipping a version forgets the release and its download`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeUpdateRepository()
            val installer = FakeInstaller()
            val vm = viewModel(repository, installer)
            vm.checkOnStart()
            advanceUntilIdle()
            vm.skip()
            advanceUntilIdle()
            assertEquals("v0.3.1", repository.skipped?.version)
            assertNull(vm.state.value.update)
            assertTrue(installer.deleted)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `later hides the announcement and the settings row brings it back`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val vm = viewModel()
            vm.checkOnStart()
            advanceUntilIdle()
            // Found by itself: only the home screen shows it.
            assertFalse(vm.state.value.requested)
            vm.dismissAnnouncement()
            assertTrue(vm.state.value.announced)
            assertEquals("v0.3.1", vm.state.value.update?.latest?.version)
            vm.showAnnouncement()
            assertFalse(vm.state.value.announced)
            // Asked for from the settings: it shows there too, until put away (#83).
            assertTrue(vm.state.value.requested)
            vm.dismissAnnouncement()
            assertFalse(vm.state.value.requested)
            vm.checkNow()
            advanceUntilIdle()
            assertTrue(vm.state.value.requested)
            assertFalse(vm.state.value.announced)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `an APK downloaded before the app closed is still offered`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val installer = FakeInstaller(kept = DownloadedUpdate("v0.3.1", 1000))
            val vm = viewModel(installer = installer)
            advanceUntilIdle()
            assertEquals("v0.3.1", vm.state.value.ready)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `an APK of a version no longer newer is deleted`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val installer = FakeInstaller(kept = DownloadedUpdate("v0.2.0", 1000))
            val vm = viewModel(installer = installer)
            advanceUntilIdle()
            assertNull(vm.state.value.ready)
            assertTrue(installer.deleted)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
