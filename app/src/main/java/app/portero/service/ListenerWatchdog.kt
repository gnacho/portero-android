package app.portero.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Brings the listener back after something killed it.
 *
 * Vendor cleaners (Honor/Huawei iAware "SmartClean" among them) kill the
 * foreground service and Android does not honour START_STICKY afterwards, so
 * the phone stayed silent until the app was opened again. An inexact repeating
 * alarm is cheap, needs no extra permission, and starting the service from it
 * is allowed while the app is exempt from battery optimisation. Starting an
 * already running service only re-runs onStartCommand, which is idempotent.
 */
object ListenerWatchdog {

    const val ACTION = "app.portero.WATCHDOG"
    const val INTERVAL_MS = 15 * 60 * 1_000L

    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, BootReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Same PendingIntent every time, so this replaces the previous alarm
        // instead of stacking a new one on every service start.
        alarms.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + INTERVAL_MS,
            INTERVAL_MS,
            intent,
        )
    }
}
