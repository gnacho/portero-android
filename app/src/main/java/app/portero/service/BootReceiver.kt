package app.portero.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.portero.PorteroApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Restarts the listener after a reboot, after the app was updated (installing
 * an update kills the process and nothing else brings it back), and whenever
 * the watchdog alarm fires in case a vendor cleaner killed it.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!shouldStart(intent.action)) return
        val app = context.applicationContext as PorteroApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // CallService.start() swallows and logs a refused start, which
                // Android does for several foreground service types launched
                // from the background.
                if (app.settings.servers.first().any { it.configured }) CallService.start(app)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        val TRIGGERS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ListenerWatchdog.ACTION,
        )

        fun shouldStart(action: String?): Boolean = action in TRIGGERS
    }
}
