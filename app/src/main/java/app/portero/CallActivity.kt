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
import app.portero.service.CallService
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
            var server by remember { mutableStateOf<Server?>(null) }
            LaunchedEffect(requested) {
                val servers = app.settings.servers.first().filter { it.configured }
                val calling = servers.firstOrNull { it.normalizedBase() == requested } ?: servers.firstOrNull()
                if (calling == null) finish() else server = calling
            }
            MaterialTheme(colorScheme = VideoScheme) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0B0F14)).safeDrawingPadding()) {
                    server?.let {
                        DoorbellCall(
                            api = app.api,
                            server = it,
                            stream = DEFAULT_DOORBELL_STREAM,
                            onDismissRing = ::dismissRing,
                            onClose = ::finish,
                        )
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

    private fun dismissRing() {
        startService(Intent(this, CallService::class.java).setAction(CallService.ACTION_DISMISS))
    }

    companion object {
        private const val EXTRA_SERVER = "server"

        fun createIntent(context: Context, server: Server): Intent =
            Intent(context, CallActivity::class.java)
                .putExtra(EXTRA_SERVER, server.normalizedBase())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
