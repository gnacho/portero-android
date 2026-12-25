package app.portero

import app.portero.ui.maskedToken
import org.junit.Assert.assertEquals
import org.junit.Test

class MaskedTokenTest {
    @Test
    fun showsOnlyTheLastFourCharacters() {
        assertEquals("••••wxyz", maskedToken("abcdefwxyz", "-"))
        assertEquals("••••", maskedToken("abc", "-"))
        assertEquals("Sin token", maskedToken("  ", "Sin token"))
    }
}
