package app.portero

import app.portero.ui.doorAudioAudible
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The doorbell's microphone is heard only after answering and in front. */
class DoorAudioGateTest {
    @Test
    fun aRingStaysSilentUntilTheCallIsAnswered() {
        assertFalse(doorAudioAudible(answeredHere = false, inForeground = true))
        assertFalse(doorAudioAudible(answeredHere = false, inForeground = false))
    }

    @Test
    fun answeredButInTheBackgroundStaysSilent() {
        assertFalse(doorAudioAudible(answeredHere = true, inForeground = false))
    }

    @Test
    fun answeredAndInFrontIsAudible() {
        assertTrue(doorAudioAudible(answeredHere = true, inForeground = true))
    }
}
