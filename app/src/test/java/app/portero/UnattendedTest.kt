package app.portero

import app.portero.data.WiboxState
import app.portero.media.ReplyState
import app.portero.ui.CallUiState
import app.portero.ui.UNATTENDED_MS
import app.portero.ui.awaitUnattended
import app.portero.ui.callInUse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UnattendedTest {

    private val idle = CallUiState(callState = "idle")

    @Test
    fun `a finished call is out of use`() {
        assertFalse(callInUse(idle, ringing = false))
        assertFalse(callInUse(CallUiState(callState = "sin conexión"), ringing = false))
    }

    @Test
    fun `ringing, talking and opening keep the call in use`() {
        assertTrue(callInUse(idle, ringing = true))
        assertTrue(callInUse(idle.copy(ringing = true), ringing = false))
        assertTrue(callInUse(idle.copy(callState = "onCall"), ringing = false))
        assertTrue(callInUse(idle.copy(microphone = true), ringing = false))
        assertTrue(callInUse(idle.copy(busy = true), ringing = false))
        assertTrue(callInUse(idle.copy(reply = ReplyState.Preparing("r")), ringing = false))
        assertTrue(callInUse(idle.copy(wibox = WiboxState(opening = true)), ringing = false))
    }

    @Test
    fun `it ends after the whole time locked and out of use`() = runTest {
        awaitUnattended(locked = { true }, inUse = { false })
        assertEquals(UNATTENDED_MS, currentTime)
    }

    @Test
    fun `a call in use or an unlocked phone starts the count again`() = runTest {
        awaitUnattended(locked = { currentTime != 45_000L }, inUse = { currentTime <= 20_000L })
        assertEquals(45_000L + UNATTENDED_MS, currentTime)
    }

    @Test
    fun `it never ends while somebody talks`() = runTest {
        val job = launch { awaitUnattended(locked = { true }, inUse = { true }) }
        advanceTimeBy(10 * 60_000L)
        assertTrue(job.isActive)
        job.cancel()
    }
}
