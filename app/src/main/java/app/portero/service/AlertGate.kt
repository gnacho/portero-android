package app.portero.service

import app.portero.data.DoorbellAlert

/**
 * Decides which doorbell alerts become a notification while the app is in the
 * background. Kept apart from the service, like [RingPolicy], so the rule can
 * be tested without a device.
 *
 * Only what the owner did not cause is worth a notification: motion and person
 * detection, station alarms and rejected cards. Door open and close, and valid
 * card passes, are mostly the owner and would only be noise. Motion comes in
 * bursts, so each kind is let through at most once per [gapMs] and server.
 */
class AlertGate(private val gapMs: Long = MOTION_GAP_MS) {

    private val lastShown = mutableMapOf<String, Long>()
    private val lastSerial = mutableMapOf<String, Long>()

    @Synchronized
    fun admit(server: String, alert: DoorbellAlert, nowMs: Long): Boolean {
        if (alert.state.isNotBlank() && !alert.state.equals("active", ignoreCase = true)) return false
        if (alert.serial > 0) {
            if (lastSerial[server] == alert.serial) return false
            lastSerial[server] = alert.serial
        }
        val kind = kindOf(alert) ?: return false
        if (kind == MOTION || kind == PERSON) {
            val key = "$server|$kind"
            val last = lastShown[key]
            if (last != null && nowMs - last < gapMs) return false
            lastShown[key] = nowMs
        }
        return true
    }

    companion object {
        const val MOTION_GAP_MS = 60_000L
        private const val MOTION = "motion"
        private const val PERSON = "person"

        /** The kind of a notifiable alert, or null when it is not worth one. */
        fun kindOf(alert: DoorbellAlert): String? = when {
            alert.type.equals("motiondetection", ignoreCase = true) ||
                alert.type.equals("VMD", ignoreCase = true) -> MOTION
            alert.type.equals("humanDetection", ignoreCase = true) ||
                alert.type.equals("PeopleDetection", ignoreCase = true) -> PERSON
            alert.access && alert.major == 1 -> "alarm"
            alert.access && alert.cardRejected -> "card"
            else -> null
        }
    }
}
