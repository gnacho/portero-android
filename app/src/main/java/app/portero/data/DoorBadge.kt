package app.portero.data

/**
 * The plate a door shows next to its name: a short label and one of a fixed
 * set of colours. Stored with the server on this phone only.
 */
data class DoorBadge(val label: String, val colorIndex: Int) {
    val argb: Long get() = PALETTE[colorIndex]

    companion object {
        /** Seven plate colours from the mock-up, all readable with white text. */
        val PALETTE: List<Long> = listOf(
            0xFF1D46B0, // blue
            0xFF11614A, // green
            0xFF6B2A5B, // plum
            0xFF7D5200, // amber
            0xFF0B5C70, // teal
            0xFF8A1F3D, // crimson
            0xFF39424F, // slate
        )

        const val MAX_LABEL = 3

        /**
         * The plate of the server at [index] in the saved list. Servers saved
         * before plates existed get their position as number and a colour in
         * turn, so an upgrade shows distinct plates without asking anything.
         */
        fun of(server: Server, index: Int): DoorBadge {
            val label = server.badge.trim().take(MAX_LABEL).trim().ifBlank { (index + 1).toString() }
            val color = if (server.color in PALETTE.indices) server.color else Math.floorMod(index, PALETTE.size)
            return DoorBadge(label, color)
        }
    }
}
