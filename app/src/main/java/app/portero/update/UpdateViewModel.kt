package app.portero.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the updater is doing, as the screens show it. */
data class UpdateUiState(
    /** The release to offer, or null when there is nothing to announce. */
    val update: AppUpdate? = null,
    /** The announcement was shown and put away; the row in the settings still offers it. */
    val announced: Boolean = false,
    /** The user asked for it from the settings, so it may show there too (#83). */
    val requested: Boolean = false,
    val checking: Boolean = false,
    /** Bytes downloaded of the total, while a download is running. */
    val download: UpdateDownloadProgress.Progress? = null,
    /** The version whose APK is downloaded and ready to install. */
    val ready: String? = null,
    /** The system has not been allowed to let this app install apps. */
    val needsInstallPermission: Boolean = false,
    val message: UpdateMessage? = null,
)

/** Something the user is told once. */
sealed interface UpdateMessage {
    /** The installed version is the newest one. */
    data object UpToDate : UpdateMessage

    /** GitHub refused the check until [retryAtMillis] (0 when it did not say). */
    data class RateLimited(val retryAtMillis: Long) : UpdateMessage

    /** The check could not reach GitHub. */
    data object CheckFailed : UpdateMessage

    /** The download failed or the APK did not match its checksum. */
    data object DownloadFailed : UpdateMessage
}

/**
 * Announces new releases and installs them. [installedVersion] is the running build's version
 * name; a build whose name is not a release version never offers an update.
 */
class UpdateViewModel(
    private val repository: UpdateRepository,
    private val installer: UpdateInstaller,
    private val installedVersion: String,
) : ViewModel() {

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    /** The download waits for the install permission: it resumes when the user comes back (#77). */
    private var resumeAfterPermission = false

    init {
        // An APK downloaded before the app was closed is still there, ready to install.
        installer.downloaded()?.let { downloaded ->
            if (AppVersion.isUpdate(downloaded.version, installedVersion)) {
                _state.update { it.copy(ready = downloaded.version) }
            } else {
                installer.deleteDownloaded()
            }
        }
    }

    /** The check the app runs when it opens: asks GitHub at most once a day. */
    fun checkOnStart() {
        viewModelScope.launch {
            val update = repository.availableUpdate(installedVersion) ?: return@launch
            _state.update { if (it.update == null) it.copy(update = update) else it }
        }
    }

    /** The check behind "Check for updates": asks GitHub now and reports the outcome. */
    fun checkNow() {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true, message = null) }
        viewModelScope.launch {
            val result = repository.checkNow(installedVersion)
            _state.update { state ->
                val update = result.getOrNull()
                val failure = result.exceptionOrNull()
                state.copy(
                    checking = false,
                    update = update ?: state.update,
                    announced = if (update != null) false else state.announced,
                    requested = update != null || state.requested,
                    message = when {
                        failure is GitHubRateLimitException ->
                            UpdateMessage.RateLimited(failure.retryAtMillis ?: 0)
                        failure != null -> UpdateMessage.CheckFailed
                        update == null -> UpdateMessage.UpToDate
                        else -> null
                    },
                )
            }
        }
    }

    /** Downloads the APK of the announced release, checking it against its checksum. */
    fun download() {
        val release = _state.value.update?.latest ?: return
        if (release.apk?.sha256 == null) return
        if (!installer.canInstall()) {
            resumeAfterPermission = true
            _state.update { it.copy(needsInstallPermission = true) }
            return
        }
        resumeAfterPermission = false
        if (downloadJob?.isActive == true) return
        _state.update {
            it.copy(
                download = UpdateDownloadProgress.Progress(0, release.apk.size),
                message = null,
            )
        }
        downloadJob = viewModelScope.launch {
            try {
                installer.download(release).collect { progress ->
                    when (progress) {
                        is UpdateDownloadProgress.Progress ->
                            _state.update { it.copy(download = progress) }
                        UpdateDownloadProgress.Done -> {
                            _state.update { it.copy(download = null, ready = release.version) }
                            // Verified: straight to the system installer, no extra tap (#77).
                            installer.install(release.version)
                        }
                    }
                }
            } catch (e: Exception) {
                installer.deleteDownloaded()
                _state.update { it.copy(download = null, message = UpdateMessage.DownloadFailed) }
            }
        }
    }

    /** Cancels a running download and deletes what it had written. */
    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        installer.deleteDownloaded()
        _state.update { it.copy(download = null) }
    }

    /** Opens the system installer for the APK already downloaded. */
    fun install() {
        val version = _state.value.ready ?: return
        if (!installer.canInstall()) {
            _state.update { it.copy(needsInstallPermission = true) }
            return
        }
        installer.install(version)
    }

    /** Sends the user to the system setting that allows this app to install apps. */
    fun openInstallSettings() {
        _state.update { it.copy(needsInstallPermission = false) }
        installer.openInstallSettings()
    }

    fun installPermissionHandled() {
        resumeAfterPermission = false
        _state.update { it.copy(needsInstallPermission = false) }
    }

    /** The app is back in front: if the user went to allow installs and did, carry on. */
    fun onAppResumed() {
        if (resumeAfterPermission && installer.canInstall()) download()
    }

    /** Puts the announcement away for this start, keeping the row in the settings. */
    fun dismissAnnouncement() {
        _state.update { it.copy(announced = true, requested = false) }
    }

    /** Shows the announcement again, for the row in the settings. */
    fun showAnnouncement() {
        _state.update { it.copy(announced = false, requested = true) }
    }

    /** Never announces this release (or an older one) again. */
    fun skip() {
        val release = _state.value.update?.latest ?: return
        viewModelScope.launch {
            repository.skip(release)
            installer.deleteDownloaded()
            _state.update { UpdateUiState() }
        }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    companion object {
        fun factory(
            repository: UpdateRepository,
            installer: UpdateInstaller,
            installedVersion: String,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                UpdateViewModel(repository, installer, installedVersion) as T
        }
    }
}
