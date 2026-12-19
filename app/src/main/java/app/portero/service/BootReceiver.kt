package app.portero.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the listener after a reboot so the phone keeps ringing. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // CallService.start() swallows and logs a refused start, which Android
        // does for several foreground service types launched from BOOT_COMPLETED.
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            CallService.start(context)
        }
    }
}
