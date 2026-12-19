package app.portero.update

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Downloads the APK of a release into the app's cache and hands it to the system installer. Only
 * the assets of this repository's releases are downloaded, over HTTPS, and the file is kept only
 * when it matches the SHA-256 the release publishes for it.
 *
 * Installing a build signed with another key is refused by Android itself: the checksum only
 * guards against a corrupt or truncated download.
 */
class ApkUpdateInstaller(
    private val context: Context,
    private val client: OkHttpClient,
    private val downloadBase: String = DOWNLOAD_BASE,
) : UpdateInstaller {

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun openInstallSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri(),
        )
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun download(release: AppRelease): Flow<UpdateDownloadProgress> = flow {
        val apk = release.apk ?: throw IOException("The release has no APK")
        if (!apk.url.startsWith(downloadBase)) {
            throw IOException("Not an asset of this repository's releases")
        }
        val expected = apk.sha256 ?: throw IOException("The release publishes no checksum")
        val directory = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
        val part = File(directory, "download.part")
        val kept = File(directory, apkName(release.version))
        try {
            val request = Request.Builder()
                .url(apk.url)
                .header("Accept", "application/octet-stream")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("The server answered ${response.code}")
                val body = response.body
                val total = apk.size.takeIf { it > 0 } ?: body.contentLength().coerceAtLeast(0)
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var reported = 0L
                var lastEmit = 0L
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            // At most one report every EMIT_INTERVAL_MS: the UI needs no more.
                            val time = System.nanoTime() / 1_000_000
                            if (time - lastEmit >= EMIT_INTERVAL_MS) {
                                lastEmit = time
                                reported = downloaded
                                emit(UpdateDownloadProgress.Progress(downloaded, total))
                            }
                        }
                    }
                }
                if (reported != downloaded) {
                    emit(UpdateDownloadProgress.Progress(downloaded, total))
                }
                if (!digest.digest().toHex().equals(expected, ignoreCase = true)) {
                    throw IOException("The APK does not match its checksum")
                }
            }
            if (!part.renameTo(kept)) throw IOException("Could not keep the downloaded APK")
            // Only the APK of this release is kept: an older one is not going to be installed.
            directory.listFiles()?.forEach { if (it.name != kept.name) it.delete() }
            emit(UpdateDownloadProgress.Done)
        } catch (e: Throwable) {
            // A failed or cancelled download leaves nothing behind.
            part.delete()
            throw e
        }
    }.flowOn(Dispatchers.IO)

    override fun install(version: String) {
        val file = File(File(context.cacheDir, DIRECTORY), apkName(version))
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    override fun downloaded(): DownloadedUpdate? {
        val file = File(context.cacheDir, DIRECTORY).listFiles()
            ?.firstOrNull { versionOfApk(it.name) != null }
            ?: return null
        val version = versionOfApk(file.name) ?: return null
        return DownloadedUpdate(version, file.length())
    }

    override fun deleteDownloaded() {
        File(context.cacheDir, DIRECTORY).listFiles()?.forEach { it.delete() }
    }

    companion object {
        /** Only assets of this repository's releases are downloaded. */
        const val DOWNLOAD_BASE = "https://github.com/gnacho/portero-android/releases/download/"

        private const val DIRECTORY = "updates"
        private const val PREFIX = "update-"
        private const val APK_MIME = "application/vnd.android.package-archive"
        private const val EMIT_INTERVAL_MS = 100L
        private const val BUFFER_SIZE = 64 * 1024
    }
}

/** The provider the system installer reads the downloaded APK through. */
class UpdateFileProvider : FileProvider()

/** The name the APK of [version] is kept as. */
internal fun apkName(version: String): String = "update-$version.apk"

/** The version of the kept APK named [name], or null when [name] is not one of them. */
internal fun versionOfApk(name: String): String? = name
    .takeIf { it.startsWith("update-") && it.endsWith(".apk") }
    ?.removePrefix("update-")
    ?.removeSuffix(".apk")
    ?.takeIf { it.isNotEmpty() }

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
