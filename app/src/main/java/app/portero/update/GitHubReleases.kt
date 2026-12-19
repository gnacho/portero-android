package app.portero.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeParseException

/** The releases of the repository the app is published from. */
object GitHubReleases {

    /** How many recent releases are read: enough to list what changed across a few versions. */
    private const val PER_PAGE = 10

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The recent releases of [owner]/[repo], newest first, without drafts. Throws
     * [GitHubRateLimitException] when GitHub refuses the request for the hourly limit, and
     * [IOException] for anything else.
     */
    fun fetch(client: OkHttpClient, owner: String, repo: String): List<AppRelease> {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo/releases?per_page=$PER_PAGE")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw failure(response)
            return parse(response.body.string(), owner, repo)
        }
    }

    /** The releases in the answer [body], without drafts, newest first as GitHub sends them. */
    internal fun parse(body: String, owner: String, repo: String): List<AppRelease> {
        val releases = try {
            json.decodeFromString(ListSerializer(ReleaseDto.serializer()), body)
        } catch (e: Exception) {
            throw IOException("GitHub answered something unexpected", e)
        }
        return releases.filterNot { it.draft }.map { it.toRelease(owner, repo) }
    }

    /** What a refused request means: the hourly limit, or any other failure. */
    private fun failure(response: Response): Exception {
        val remaining = response.header("x-ratelimit-remaining")?.toLongOrNull()
        val limited = (response.code == 403 || response.code == 429) && remaining == 0L
        if (!limited) return IOException("GitHub answered ${response.code}")
        val reset = response.header("x-ratelimit-reset")?.toLongOrNull()?.times(1000)
        val retryAfter = response.header("retry-after")?.toLongOrNull()
            ?.let { System.currentTimeMillis() + it * 1000 }
        return GitHubRateLimitException(reset ?: retryAfter)
    }
}

@Serializable
private class ReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<AssetDto> = emptyList(),
) {
    fun toRelease(owner: String, repo: String): AppRelease = AppRelease(
        version = tagName,
        url = htmlUrl,
        notes = body.orEmpty(),
        publishedAt = publishedAt?.let { parseInstant(it) },
        apk = assets.firstOrNull { it.isApkOf(owner, repo) }?.let {
            ReleaseApk(it.downloadUrl, it.size, it.sha256())
        },
    )
}

@Serializable
private class AssetDto(
    val name: String = "",
    val size: Long = 0,
    @SerialName("browser_download_url") val downloadUrl: String = "",
    /** `sha256:<hex>` as GitHub publishes it for the asset; absent on older releases. */
    val digest: String? = null,
) {
    /** An APK attached to a release of this repository, downloaded over HTTPS. */
    fun isApkOf(owner: String, repo: String): Boolean =
        name.endsWith(".apk", ignoreCase = true) &&
            downloadUrl.startsWith("https://github.com/$owner/$repo/releases/download/")

    fun sha256(): String? = digest
        ?.removePrefix("sha256:")
        ?.takeIf { it.length == 64 && it.all { c -> c.isDigit() || c in 'a'..'f' || c in 'A'..'F' } }
}

/** The epoch milliseconds of an ISO-8601 instant, or null when it is not one. */
private fun parseInstant(text: String): Long? = try {
    Instant.parse(text).toEpochMilli()
} catch (_: DateTimeParseException) {
    null
}
