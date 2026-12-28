package app.portero.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.ServiceCompat
import app.portero.CallActivity
import app.portero.MainActivity
import app.portero.PorteroApp
import app.portero.R
import app.portero.data.CallAction
import app.portero.data.Capabilities
import app.portero.data.CallEvent
import app.portero.data.DoorbellAlert
import app.portero.data.HttpStatusException
import app.portero.data.QuietHours
import app.portero.data.LiveEvent
import app.portero.data.Server
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import app.portero.data.ActivityLog
import app.portero.data.LocalKinds
import kotlinx.coroutines.launch

/**
 * Keeps one event stream per configured server so the phone rings when any
 * doorbell is pressed, without a push service.
 */
class CallService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /**
     * Watchers by server base URL, with the server they were started for. The
     * credentials are part of it on purpose: a loop that gave up on a rejected
     * token has to be replaced once the token changes, and a finished job in
     * the map looks exactly like a running one.
     */
    private val streams = mutableMapOf<String, Stream>()

    private data class Stream(val server: Server, val job: Job)

    /** The single collector of the server list that keeps [streams] in sync. */
    private var watcher: Job? = null
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var ringTimeout: Job? = null
    /** Doors ringing now; guarded by itself because every stream reports on its own thread. */
    private val book = RingBook()
    private val ringServers = mutableMapOf<String, Server>()
    /** Latest saved settings per door: name, plate and "Sonar en este móvil" apply without reconnecting. */
    private val live = java.util.concurrent.ConcurrentHashMap<String, Server>()
    /** Doors with ringing off that are ringing now, so each ring is logged once. */
    private val silentRings = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val alertGate = AlertGate()

    private val api get() = (application as PorteroApp).api
    private val settingsRepo get() = (application as PorteroApp).settings

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
        ServiceCompat.startForeground(
            this,
            SERVICE_NOTIFICATION_ID,
            serviceNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
        vibrator = getSystemService(Vibrator::class.java)
        ListenerWatchdog.schedule(this)
        if (!canUseFullScreenIntent()) {
            Log.w(TAG, "full-screen intent not allowed: the call screen will be a banner only")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRinging()
                stopSelf()
                return START_NOT_STICKY
            }

            // Without a server: the call screen went away, silence every door.
            ACTION_DISMISS -> intent.getStringExtra(EXTRA_SERVER)?.let(::endRing) ?: stopRinging()

            ACTION_REJECT -> {
                val base = intent.getStringExtra(EXTRA_SERVER)
                val (server, simulated) = synchronized(book) {
                    val target = base ?: book.doors.firstOrNull()
                    ringServers[target] to (target != null && target in book.simulated)
                }
                server?.let { endRing(it.normalizedBase()) }
                // A token that may only open is refused the reject; the ring just ends.
                if (server != null && !simulated && !Capabilities.of(server).limited) {
                    scope.launch {
                        runCatching { api.action(server, CallAction.REJECT) }
                            .onFailure { Log.w(TAG, "reject failed: ${it.message}") }
                    }
                }
            }

            ACTION_TEST -> intent.getStringExtra(EXTRA_SERVER)?.let { base ->
                scope.launch {
                    val server = settingsRepo.servers.first().firstOrNull { it.normalizedBase() == base }
                        ?: return@launch
                    val change = synchronized(book) {
                        book.startTest(base).also { if (it != RingBook.Change.NONE) ringServers[base] = server }
                    }
                    ring(server, change, simulated = true)
                }
            }
        }
        connect()
        return START_STICKY
    }

    /**
     * specialUse has no time limit, so this should never fire. It is here so a
     * future platform change shows up in the log instead of killing the app.
     */
    @RequiresApi(35)
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "onTimeout(startId=$startId, type=$fgsType): foreground time limit reached")
    }

    /**
     * Every start command lands here, including the watchdog every fifteen
     * minutes and the dismiss action, so only the first one may start watching:
     * a second collector would race the first over [streams].
     */
    private fun connect() {
        if (watcher?.isActive == true) return
        watcher = scope.launch {
            settingsRepo.servers.collect { servers ->
                val wanted = servers.filter { it.configured }.associateBy { it.normalizedBase() }
                live.keys.retainAll(wanted.keys)
                live.putAll(wanted)
                (streams.keys - wanted.keys).forEach { streams.remove(it)?.job?.cancel() }
                wanted.forEach { (base, server) ->
                    val current = streams[base]
                    // Restart when the watcher is gone, when it stopped by
                    // itself, or when the server it was started for is no
                    // longer the server that is configured. Without the last
                    // two, fixing a rejected token in settings would leave the
                    // phone silent until the service was restarted.
                    val stale = current == null ||
                        !current.job.isActive ||
                        current.server.connection() != server.connection()
                    if (stale) {
                        current?.job?.cancel()
                        streams[base] = Stream(
                            server,
                            scope.launch { liveLoop(server) },
                        )
                    }
                }
                Log.i(TAG, "watching ${wanted.size} server(s)")
            }
        }
    }

    /**
     * One stream carries the call state and the doorbell alerts: one
     * connection and one keepalive on the phone instead of two (#103). A
     * backend that predates /api/stream answers 404 and the two old loops
     * take over.
     */
    private suspend fun liveLoop(server: Server) {
        var backoff = RetryPolicy.MIN_MS
        while (true) {
            var wait = backoff
            try {
                api.stream(server).collect { item ->
                    // A delivered event means the connection works, so the next
                    // failure starts over from the short delay.
                    backoff = RetryPolicy.MIN_MS
                    when (item) {
                        is LiveEvent.State -> onEvent(server, item.state)
                        is LiveEvent.Alert -> onAlert(server, item.alert)
                    }
                }
                backoff = RetryPolicy.MIN_MS
                wait = RetryPolicy.MIN_MS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if ((e as? HttpStatusException)?.code == 404) {
                    Log.i(TAG, "stream (${server.name}): server has no /api/stream, back to the two old streams")
                    coroutineScope {
                        launch { loop(server) }
                        launch { alertLoop(server) }
                    }
                    return
                }
                Log.w(TAG, "stream (${server.name}): ${e.message}")
                when (val decision = RetryPolicy.decide(e, backoff)) {
                    RetryPolicy.Decision.GiveUp -> {
                        reportTrouble(server, getString(R.string.service_token_rejected))
                        return
                    }
                    is RetryPolicy.Decision.Wait -> {
                        wait = decision.waitMs
                        backoff = decision.nextBackoff
                        if ((e as? HttpStatusException)?.isThrottled == true) {
                            reportTrouble(server, getString(R.string.service_rate_limited))
                        }
                    }
                }
            }
            delay(wait)
        }
    }

    private suspend fun loop(server: Server) {
        var backoff = RetryPolicy.MIN_MS
        while (true) {
            var wait = backoff
            try {
                api.events(server).collect { event ->
                    // A delivered event means the connection works, so the next
                    // failure starts over from the short delay.
                    backoff = RetryPolicy.MIN_MS
                    onEvent(server, event)
                }
                backoff = RetryPolicy.MIN_MS
                wait = RetryPolicy.MIN_MS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "event stream (${server.name}): ${e.message}")
                when (val decision = RetryPolicy.decide(e, backoff)) {
                    RetryPolicy.Decision.GiveUp -> {
                        reportTrouble(server, getString(R.string.service_token_rejected))
                        return
                    }
                    is RetryPolicy.Decision.Wait -> {
                        wait = decision.waitMs
                        backoff = decision.nextBackoff
                        if ((e as? HttpStatusException)?.isThrottled == true) {
                            reportTrouble(server, getString(R.string.service_rate_limited))
                        }
                    }
                }
            }
            delay(wait)
        }
    }

    /**
     * Second stream per server: discrete doorbell alerts (motion, alarms,
     * rejected cards). It never reports trouble itself; the call stream on the
     * same server and token already does. A 404 means the backend has no
     * doorbell, so there is nothing to wait for.
     */
    private suspend fun alertLoop(server: Server) {
        // A token that may only open gets 403 here; ask what it may do first.
        val caps = Capabilities.of(server).takeIf { it.limited }
            ?: runCatching { api.capabilities(server) }.getOrNull()?.also { Capabilities.put(server, it) }
        if (caps?.limited == true) {
            Log.i(TAG, "alert stream (${server.name}) skipped: token only opens the door")
            return
        }
        var backoff = RetryPolicy.MIN_MS
        while (true) {
            var wait = backoff
            try {
                api.alerts(server).collect { alert ->
                    backoff = RetryPolicy.MIN_MS
                    onAlert(server, alert)
                }
                backoff = RetryPolicy.MIN_MS
                wait = RetryPolicy.MIN_MS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = e as? HttpStatusException
                if (status?.isAuthFailure == true || status?.code == 404) {
                    Log.i(TAG, "alert stream (${server.name}) stopped: ${e.message}")
                    return
                }
                when (val decision = RetryPolicy.decide(e, backoff)) {
                    RetryPolicy.Decision.GiveUp -> return
                    is RetryPolicy.Decision.Wait -> {
                        wait = decision.waitMs
                        backoff = decision.nextBackoff
                    }
                }
            }
            delay(wait)
        }
    }

    /** Quiet hours for this door: nothing sounds or buzzes inside the slot. */
    private fun quietNow(server: Server): Boolean {
        val now = java.time.LocalTime.now()
        return server.quietAt(now.hour * 60 + now.minute)
    }

    private fun onAlert(server: Server, alert: DoorbellAlert) {
        val base = server.normalizedBase()
        if (!alertGate.admit(base, alert, System.currentTimeMillis())) return
        when {
            alert.motion -> ActivityLog.add(base, LocalKinds.MOTION)
            alert.person -> ActivityLog.add(base, LocalKinds.PERSON)
        }
        Log.i(TAG, "alert ${server.name} type=${alert.type} major=${alert.major} minor=${alert.minor}")
        // Notifications off for this door: Activity still gets it, no notification (#69).
        val current = live[base] ?: server
        if (!current.alerts) return
        val title = server.name.ifBlank { getString(R.string.app_name) }
        val channel = if (quietNow(current)) CHANNEL_ALERTS_QUIET else CHANNEL_ALERTS
        val notification = Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(title)
            .setContentText(listOf(alert.clock, alert.label).filter { it.isNotBlank() }.joinToString(" · "))
            .setCategory(Notification.CATEGORY_EVENT)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    4,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        notificationManager().notify(ALERT_NOTIFICATION_BASE + (base.hashCode() and 0xffff), notification)
    }

    /**
     * The service has no UI of its own while it runs, so its own notification is
     * where a problem has to show up. Anything else leaves the user with a phone
     * that silently stopped ringing.
     */
    private fun reportTrouble(server: Server, text: String) {
        Log.w(TAG, "trouble (${server.name}): $text")
        notificationManager().notify(SERVICE_NOTIFICATION_ID, serviceNotification(text))
    }

    /**
     * While all is well the notification only exists because Android requires
     * one for a foreground service: no text, silent, no status bar icon (#53).
     * Android raises a foreground service channel to LOW at least, so MIN is not
     * an option; the user can still turn the channel off from Settings and the
     * service keeps listening. A problem to fix goes to a visible channel.
     */
    private fun serviceNotification(trouble: String? = null): Notification {
        val builder = Notification.Builder(this, if (trouble == null) CHANNEL_SERVICE else CHANNEL_TROUBLE)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.app_name))
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    2,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        if (trouble != null) {
            builder.setContentText(trouble).setStyle(Notification.BigTextStyle().bigText(trouble))
        }
        return builder.build()
    }

    private fun onEvent(started: Server, event: CallEvent) {
        val base = started.normalizedBase()
        val server = live[base] ?: started
        Log.i(TAG, "event ${server.name} call=${event.call} active=${event.active} ringing=${event.ringing}")
        // "Sonar en este móvil" off: the ring is only written to Activity.
        if (!server.ring) {
            if (event.ringing && silentRings.add(base)) ActivityLog.add(base, LocalKinds.RING)
            if (!event.ringing) silentRings.remove(base)
            return
        }
        silentRings.remove(base)
        val change = synchronized(book) {
            book.onEvent(event, base).also { if (it == RingBook.Change.FIRST || it == RingBook.Change.ANOTHER) ringServers[base] = server }
        }
        when (change) {
            RingBook.Change.FIRST, RingBook.Change.ANOTHER -> {
                ActivityLog.add(base, LocalKinds.RING)
                ring(server, change, simulated = false)
            }
            RingBook.Change.ENDED, RingBook.Change.LAST_ENDED -> ended(base, change)
            RingBook.Change.NONE -> Unit
        }
    }

    /**
     * The first door takes the screen and the tone. A second one while the first
     * still rings only posts its own call notification: the call screen shows it
     * as "también llaman en" instead of jumping away from the first.
     */
    private fun ring(server: Server, change: RingBook.Change, simulated: Boolean) {
        if (change != RingBook.Change.FIRST && change != RingBook.Change.ANOTHER) return
        synchronized(book) { Ringing.publish(book) }
        val first = change == RingBook.Change.FIRST
        Log.i(TAG, "ring ${server.name}: first=$first simulated=$simulated")
        // A refused notification must never take the listener down with it.
        runCatching {
            notificationManager().notify(callNotificationId(server.normalizedBase()), callNotification(server, first, simulated))
        }.onFailure { Log.w(TAG, "call notification refused: ${it.message}") }
        if (!first) return

        acquireWakeLock()
        // "Silenciar llamadas": the call screen and notification, no tone or buzz (#69).
        // Quiet hours do the same inside their slot, calls and alerts alike.
        if (!server.silent && !quietNow(server)) {
            playRingtone(server.ringVolume)
            vibrate()
        }
        armTimeout()
    }

    /** Nobody picks up: give up on every door. Restarted when a door is left ringing alone. */
    private fun armTimeout() {
        ringTimeout?.cancel()
        ringTimeout = scope.launch {
            delay(RING_TIMEOUT_MS)
            Log.i(TAG, "ring: nobody picked up after ${RING_TIMEOUT_MS / 1000}s")
            stopRinging()
        }
    }

    private fun endRing(base: String) {
        ended(base, synchronized(book) { book.remove(base) })
    }

    private fun ended(base: String, change: RingBook.Change) {
        if (change != RingBook.Change.ENDED && change != RingBook.Change.LAST_ENDED) return
        synchronized(book) { ringServers.remove(base) }
        synchronized(book) { Ringing.publish(book) }
        notificationManager().cancel(callNotificationId(base))
        // The door left ringing gets its own full time, not what the first one had left.
        if (change == RingBook.Change.LAST_ENDED) silence() else armTimeout()
    }

    private fun callNotificationId(base: String) = CALL_NOTIFICATION_BASE + (base.hashCode() and 0xfff)

    private fun callNotification(server: Server, fullScreen: Boolean, simulated: Boolean): Notification {
        val title = server.name.ifBlank { getString(R.string.app_name) }
        val code = server.normalizedBase().hashCode() and 0xfff
        val answer = activityIntent(server, requestCode = 0x10000 + code)
        val decline = PendingIntent.getService(
            this,
            0x20000 + code,
            Intent(this, CallService::class.java)
                .setAction(ACTION_REJECT)
                .putExtra(EXTRA_SERVER, server.normalizedBase()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = Notification.Builder(this, CHANNEL_CALL)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(title)
            .setContentText(getString(if (simulated) R.string.call_test_ringing else R.string.call_ringing))
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(answer)
        // Only the first door may take the screen; the call screen offers the rest.
        if (fullScreen) builder.setFullScreenIntent(answer, true)

        // CallStyle is only accepted with a full-screen intent: the second door
        // gets plain actions, or Android refuses the notification and throws.
        // A token that may only open cannot answer or reject (#71): its actions
        // say what they do, ignore the ring or look at the door.
        if (Capabilities.of(server).limited && !simulated) {
            builder
                .addAction(
                    Notification.Action.Builder(null, getString(R.string.call_dismiss), decline).build(),
                )
                .addAction(
                    Notification.Action.Builder(null, getString(R.string.call_view), answer).build(),
                )
        } else if (fullScreen && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val caller = Person.Builder().setName(title).setImportant(true).build()
            builder.setStyle(Notification.CallStyle.forIncomingCall(caller, decline, answer))
        } else {
            builder
                .addAction(
                    Notification.Action.Builder(null, getString(R.string.call_reject), decline).build(),
                )
                .addAction(
                    Notification.Action.Builder(null, getString(R.string.call_answer), answer).build(),
                )
        }
        return builder.build()
    }

    private fun activityIntent(server: Server, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            this,
            requestCode,
            CallActivity.createIntent(this, server),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Keeps the CPU awake while ringing so the tone and the stream do not stall. */
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java) ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "portero:ringing").apply {
            setReferenceCounted(false)
            acquire(RING_TIMEOUT_MS + 5_000)
        }
    }

    private fun playRingtone(volumePercent: Int = 100) {
        player?.release()
        player = null
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: return
        // A tone that will not play must not take the service down with it:
        // the call screen and the vibration still tell somebody is at the door.
        val next = MediaPlayer()
        player = next
        runCatching {
            next.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            next.setDataSource(this@CallService, uri)
            next.isLooping = true
            // Relative to the phone's ring volume, which stays the user's to set.
            val v = volumePercent.coerceIn(0, 100) / 100f
            next.setVolume(v, v)
            next.prepare()
            next.start()
        }.onFailure {
            Log.w(TAG, "ringtone failed: ${it::class.simpleName}: ${it.message}")
            next.release()
            if (player === next) player = null
        }
    }

    private fun vibrate() {
        val v = vibrator ?: return
        val pattern = longArrayOf(0, 700, 500)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, 0)
        }
    }

    /** Every door at once: timeout, stop, the call screen closing. */
    private fun stopRinging() {
        val ringing = synchronized(book) {
            book.doors.also {
                book.clear()
                ringServers.clear()
            }
        }
        synchronized(book) { Ringing.publish(book) }
        ringing.forEach { notificationManager().cancel(callNotificationId(it)) }
        silence()
    }

    private fun silence() {
        ringTimeout?.cancel()
        ringTimeout = null
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        vibrator?.cancel()
        wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
        wakeLock = null
    }

    private fun createChannels() {
        val manager = notificationManager()
        // The old channel carried its own ringtone, which played on top of the
        // looping MediaPlayer. Channels are immutable, so it is replaced.
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_CALL) }
        val call = NotificationChannel(
            CHANNEL_CALL,
            getString(R.string.channel_call),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            // Silent on purpose: the service plays and loops the ringtone.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        // Importance cannot be lowered on an existing channel: replace it.
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_SERVICE) }
        val service = NotificationChannel(
            CHANNEL_SERVICE,
            getString(R.string.channel_service),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { setShowBadge(false) }
        val trouble = NotificationChannel(
            CHANNEL_TROUBLE,
            getString(R.string.channel_trouble),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { setShowBadge(false) }
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            getString(R.string.channel_alerts),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        // Alerts posted inside quiet hours: they appear, without tone or buzz.
        val quietAlerts = NotificationChannel(
            CHANNEL_ALERTS_QUIET,
            getString(R.string.channel_alerts_quiet),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(call)
        manager.createNotificationChannel(service)
        manager.createNotificationChannel(trouble)
        manager.createNotificationChannel(alerts)
        manager.createNotificationChannel(quietAlerts)
    }

    private fun canUseFullScreenIntent(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notificationManager().canUseFullScreenIntent()
        } else {
            true
        }

    private fun notificationManager(): NotificationManager =
        getSystemService(NotificationManager::class.java)

    override fun onDestroy() {
        stopRinging()
        streams.values.forEach { it.job.cancel() }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "CallService"
        private const val LEGACY_CHANNEL_CALL = "incoming_call"
        const val CHANNEL_CALL = "incoming_call_v2"
        private const val LEGACY_CHANNEL_SERVICE = "service"
        const val CHANNEL_SERVICE = "service_quiet"
        private const val CHANNEL_TROUBLE = "service_trouble"
        private const val CHANNEL_ALERTS = "doorbell_alerts"
        private const val CHANNEL_ALERTS_QUIET = "doorbell_alerts_quiet"
        private const val ALERT_NOTIFICATION_BASE = 1_000
        private const val SERVICE_NOTIFICATION_ID = 10
        private const val CALL_NOTIFICATION_BASE = 200_000
        private const val RING_TIMEOUT_MS = 45_000L

        const val ACTION_STOP = "app.portero.STOP"
        const val ACTION_DISMISS = "app.portero.DISMISS"
        const val ACTION_REJECT = "app.portero.REJECT"
        const val ACTION_TEST = "app.portero.TEST"
        const val EXTRA_SERVER = "server"

        /** "Probar el timbre": ring this phone for a door without the doorbell. */
        fun test(context: Context, server: Server) {
            context.startService(
                Intent(context, CallService::class.java).setAction(ACTION_TEST).putExtra(EXTRA_SERVER, server.normalizedBase()),
            )
        }

        /** Silence one door (answered or rejected on screen), or all of them. */
        fun dismiss(context: Context, server: Server? = null) {
            context.startService(
                Intent(context, CallService::class.java).setAction(ACTION_DISMISS).apply {
                    server?.let { putExtra(EXTRA_SERVER, it.normalizedBase()) }
                },
            )
        }

        fun start(context: Context) {
            runCatching {
                context.startForegroundService(Intent(context, CallService::class.java))
            }.onFailure {
                Log.w(TAG, "could not start the listener: ${it::class.simpleName}: ${it.message}")
            }
        }
    }
}
