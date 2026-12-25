package app.portero

import app.portero.ui.theme.Accent
import org.junit.Assert.assertEquals
import org.junit.Test

class AccentTest {
    @Test
    fun unknownOrMissingFallsBackToSlate() {
        assertEquals(Accent.SLATE, Accent.from(null))
        assertEquals(Accent.SLATE, Accent.from(""))
        assertEquals(Accent.SLATE, Accent.from("pink"))
    }

    @Test
    fun everyAccentRoundTripsThroughItsWire() {
        Accent.entries.forEach { assertEquals(it, Accent.from(it.wire)) }
        assertEquals(Accent.entries.size, Accent.entries.map { it.wire }.toSet().size)
    }
}
