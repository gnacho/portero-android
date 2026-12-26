package app.portero

import android.app.Application
import app.portero.data.PorteroApi
import app.portero.data.SettingsRepository
import app.portero.media.ReplyClips
import app.portero.update.ApkUpdateInstaller
import app.portero.update.DataStoreUpdateStore
import app.portero.update.GitHubReleases
import app.portero.update.GitHubUpdateRepository
import app.portero.update.UpdateInstaller
import app.portero.update.UpdateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class PorteroApp : Application() {
    lateinit var api: PorteroApi
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var updateRepository: UpdateRepository
        private set
    lateinit var updateInstaller: UpdateInstaller
        private set

    /** Audio of the quick replies (#60). */
    val replyClips: ReplyClips by lazy { ReplyClips(this) }

    override fun onCreate() {
        super.onCreate()
        api = PorteroApi()
        settings = SettingsRepository(this)
        app.portero.data.ActivityLog.init(this)
        val http = updateHttpClient()
        updateRepository = GitHubUpdateRepository(
            fetchReleases = {
                withContext(Dispatchers.IO) {
                    GitHubReleases.fetch(http, UPDATE_OWNER, UPDATE_REPO)
                }
            },
            store = DataStoreUpdateStore(this),
        )
        updateInstaller = ApkUpdateInstaller(this, http)
    }

    companion object {
        /** The repository the app's releases are published from. */
        private const val UPDATE_OWNER = "gnacho"
        private const val UPDATE_REPO = "portero-android"
    }

    // The updater talks to GitHub only: no credentials, no interceptors of the doorbell API.
    private fun updateHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}
