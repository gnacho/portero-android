package app.portero

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The microphone opens after the answer succeeded, once nothing holds it. */
class TalkAfterAnswerTest {
    @Test
    fun opensWhenNothingHoldsTheMicrophone() {
        assertTrue(shouldOpenTalkAfterAnswer(microphone = false, replyActive = false))
    }

    @Test
    fun doesNotOpenTwiceOrWhileAQuickReplyPlays() {
        assertFalse(shouldOpenTalkAfterAnswer(microphone = true, replyActive = false))
        assertFalse(shouldOpenTalkAfterAnswer(microphone = false, replyActive = true))
    }
}
