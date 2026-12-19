package app.portero.update

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.updateDataStore: DataStore<Preferences> by preferencesDataStore(name = "updates")

/** [UpdateState] kept in its own DataStore file, away from the app's settings. */
class DataStoreUpdateStore(private val context: Context) : UpdateStore {

    override suspend fun read(): UpdateState {
        val prefs = context.updateDataStore.data.first()
        return UpdateState(
            checkedAt = prefs[CheckedAt] ?: 0,
            retryAt = prefs[RetryAt] ?: 0,
            skipped = prefs[Skipped],
            releases = prefs[Releases],
        )
    }

    override suspend fun write(state: UpdateState) {
        context.updateDataStore.edit { prefs ->
            prefs[CheckedAt] = state.checkedAt
            prefs[RetryAt] = state.retryAt
            state.skipped?.let { prefs[Skipped] = it } ?: prefs.remove(Skipped)
            state.releases?.let { prefs[Releases] = it } ?: prefs.remove(Releases)
        }
    }

    private companion object {
        val CheckedAt = longPreferencesKey("checked_at")
        val RetryAt = longPreferencesKey("retry_at")
        val Skipped = stringPreferencesKey("skipped_version")
        val Releases = stringPreferencesKey("releases")
    }
}
