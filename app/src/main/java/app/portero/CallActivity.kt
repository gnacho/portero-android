package app.portero

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import app.portero.ui.theme.VideoScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import app.portero.data.Server
import app.portero.service.Ringing
import app.portero.ui.Door
import androidx.compose.runtime.key
import app.portero.ui.DEFAULT_DOORBELL_STREAM
import app.portero.ui.DoorbellCall
import kotlinx.coroutines.flow.first

/**
 * An incoming call and nothing else. It is the only activity shown over the
 * lock screen: whoever picks up a locked phone can attend the door, and closing
 * the call leaves them at the lock.
 */
class CallActivity : ComponentActivity() {

    /** Normalised base URL of the server that is calling. */
    private var requested by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requested = intent.getStringExtra(EXTRA_SERVER)
        val app = application as PorteroApp
        setContent {
            var servers by remember { mutableStateOf<List<Server>?>(null) }
            LaunchedEffect(Unit) {
                servers = app.settings.servers.first()
                if (servers.orEmpty().none { it.configured }) finish()
            }
            val doors = remember(servers) { Door.group(servers.orEmpty(), emptyList()) }
            val door = doors.firstOrNull { it.key == requested } ?: doors.firstOrNull()
            MaterialTheme(colorScheme = VideoScheme) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(door?.let { Color(it.badge.argb) } ?: VideoScheme.background)
                        .safeDrawingPadding(),
                ) {
                    door?.let {
                        key(it.key) {
                            DoorbellCall(
                                api = app.api,
                                door = it,
                                stream = DEFAULT_DOORBELL_STREAM,
                                allDoors = doors,
                                closeUnattended = true,
                                onAttend = { other -> requested = other.key },
                                // Another door still ringing takes the screen; otherwise
                                // closing leaves the user where they were, at the lock.
                                onClose = {
                                    val next = Ringing.state.value.doors.firstOrNull { base -> base != it.key }
                                    if (next != null) requested = next else finish()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    /** Another door rings while this screen is up: show that one. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requested = intent.getStringExtra(EXTRA_SERVER)
    }

    companion object {
        private const val EXTRA_SERVER = "server"

        fun createIntent(context: Context, server: Server): Intent =
            Intent(context, CallActivity::class.java)
                .putExtra(EXTRA_SERVER, server.normalizedBase())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
