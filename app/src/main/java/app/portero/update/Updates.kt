package app.portero.update

import kotlinx.coroutines.flow.Flow

/**
 * A published release of the app: its tag, the page it was published on, the release notes as
 * written (Markdown) and when it was published, in epoch milliseconds (null when unknown).
 * [apk] is the installable build the release ships, when it has one.
 */
data class AppRelease(
    val version: String,
    val url: String,
    val notes: String = "",
    val publishedAt: Long? = null,
    val apk: ReleaseApk? = null,
)

/**
 * The APK attached to a release: where to download it, its size in bytes and the SHA-256 the
 * GitHub API publishes for the asset (`sha256:<hex>` reduced to the hex), when it publishes one.
 */
data class ReleaseApk(val url: String, val size: Long, val sha256: String? = null)

/** A release newer than the installed one, with every newer release found (newest first). */
data class AppUpdate(val latest: AppRelease, val releases: List<AppRelease> = listOf(latest))

/** The APK of an update that was downloaded and checked, kept until it is installed or dropped. */
data class DownloadedUpdate(val version: String, val size: Long)

/** GitHub refused the request: this network used up its unauthenticated hourly requests. */
class GitHubRateLimitException(val retryAtMillis: Long?) : Exception("GitHub rate limit")

/** How the download of a release's APK is going. */
sealed interface UpdateDownloadProgress {
    /** [downloaded] of [total] bytes so far; [total] is 0 when the size is unknown. */
    data class Progress(val downloaded: Long, val total: Long) : UpdateDownloadProgress

    /** The APK is complete and matches the checksum the release publishes. */
    data object Done : UpdateDownloadProgress
}

/** New releases of the app, published on GitHub. */
interface UpdateRepository {
    /**
     * The releases newer than [installedVersion] when the newest was not skipped, else null.
     * Asks GitHub at most once a day; in between, or when it cannot be reached, answers with
     * the releases the last check found.
     */
    suspend fun availableUpdate(installedVersion: String): AppUpdate?

    /**
     * Asks GitHub now, for "Check for updates": ignores both the once-a-day limit and a skipped
     * version. Null when the installed version is the newest (or is not a release version), a
     * failure when GitHub cannot be reached.
     */
    suspend fun checkNow(installedVersion: String): Result<AppUpdate?>

    /** Hides [release] and anything older; a newer release is announced again. */
    suspend fun skip(release: AppRelease)
}

/** Downloads an update's APK and hands it to the system installer. */
interface UpdateInstaller {
    /** The system lets this app install apps; false until the user allows it. */
    fun canInstall(): Boolean

    /** Opens the system setting where the user allows this app to install apps. */
    fun openInstallSettings()

    /**
     * Downloads [release]'s APK, reporting progress as the bytes arrive and ending with
     * [UpdateDownloadProgress.Done]. Throws when the download or its checksum fails; a failed or
     * cancelled download leaves no file behind.
     */
    fun download(release: AppRelease): Flow<UpdateDownloadProgress>

    /** Opens the system installer for the APK of [version] that [download] kept. */
    fun install(version: String)

    /** The APK [download] kept, or null when there is none. */
    fun downloaded(): DownloadedUpdate?

    /** Deletes every APK [download] kept. */
    fun deleteDownloaded()
}

/**
 * A version such as `0.2.26`, `v0.2.26`, `0.2.26-beta` or `0.2.26+build.5`. Only the numbers are
 * compared; a `-` suffix marks a pre-release, which is never offered as an update, and a `+`
 * suffix is build metadata. A build whose name is not a version (a local or CI build) is never
 * told that a release is newer.
 */
class AppVersion private constructor(
    private val numbers: List<Int>,
    val isPreRelease: Boolean,
) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int {
        for (i in 0 until maxOf(numbers.size, other.numbers.size)) {
            val diff = numbers.getOrElse(i) { 0 }.compareTo(other.numbers.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    override fun equals(other: Any?): Boolean = other is AppVersion && compareTo(other) == 0

    override fun hashCode(): Int = numbers.dropLastWhile { it == 0 }.hashCode()

    companion object {
        private val Pattern =
            Regex("""^[vV]?(\d{1,9}(?:\.\d{1,9}){0,3})(-[0-9A-Za-z.-]+)?(\+[0-9A-Za-z.-]+)?$""")

        /** Null when [text] is not a version. */
        fun parse(text: String): AppVersion? {
            val match = Pattern.matchEntire(text.trim()) ?: return null
            val numbers = match.groupValues[1].split('.').map { it.toInt() }
            return AppVersion(numbers, isPreRelease = match.groupValues[2].isNotEmpty())
        }

        /** [release] is a stable version newer than [installed]. */
        fun isUpdate(release: String, installed: String): Boolean {
            val candidate = parse(release) ?: return false
            val current = parse(installed) ?: return false
            return !candidate.isPreRelease && candidate > current
        }
    }
}
