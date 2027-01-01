package app.portero.data

/** One thing the phone needs before a doorbell press can ring it. */
enum class SetupItem {
    LOCAL_NETWORK,
    NOTIFICATIONS,
    FULL_SCREEN,
    BATTERY,
    VENDOR_AUTOSTART,
    MICROPHONE,
}

/**
 * What is granted right now. A null field means the item does not apply on this
 * phone: the local network before Android 17 or with no server on it, the
 * full-screen permission before Android 14, the vendor launch switch
 * on vendors that do not kill the listener.
 *
 * Kept free of Android types so the rules are unit tested; reading the real
 * values lives in [app.portero.service.SetupChecks].
 */
data class SetupStatus(
    val notifications: Boolean,
    val fullScreen: Boolean?,
    val battery: Boolean,
    val vendorAutostart: Boolean?,
    val microphone: Boolean,
    val localNetwork: Boolean? = null,
) {
    /** Applicable items in the order the screen shows them, with their state. */
    val items: List<Pair<SetupItem, Boolean>>
        get() = buildList {
            localNetwork?.let { add(SetupItem.LOCAL_NETWORK to it) }
            add(SetupItem.NOTIFICATIONS to notifications)
            fullScreen?.let { add(SetupItem.FULL_SCREEN to it) }
            add(SetupItem.BATTERY to battery)
            vendorAutostart?.let { add(SetupItem.VENDOR_AUTOSTART to it) }
            add(SetupItem.MICROPHONE to microphone)
        }

    /**
     * Missing items that keep the phone from ringing. The microphone is only
     * needed to talk back, so it never blocks.
     */
    val blocking: List<SetupItem>
        get() = items.filter { (item, ok) -> !ok && item != SetupItem.MICROPHONE }.map { it.first }

    val ready: Boolean get() = blocking.isEmpty()
}
