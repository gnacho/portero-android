package app.portero.data

/**
 * Quiet hours for one door, a single slot that may wrap past midnight: from
 * 23:00 to 08:00 means 23:00..23:59 and 00:00..07:59. Inside the slot nothing
 * sounds or buzzes for that door: calls still show and alerts still arrive,
 * without tone. Equal or negative bounds mean off.
 */
object QuietHours {
    const val OFF = -1
    const val DEFAULT_FROM = 23 * 60
    const val DEFAULT_TO = 8 * 60
    const val DAY_MINUTES = 24 * 60

    fun active(from: Int, to: Int, minuteOfDay: Int): Boolean {
        if (from < 0 || to < 0 || from == to) return false
        val m = ((minuteOfDay % DAY_MINUTES) + DAY_MINUTES) % DAY_MINUTES
        return if (from < to) m in from until to else m >= from || m < to
    }

    /** 23 * 60 -> "23:00". */
    fun format(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)
}
