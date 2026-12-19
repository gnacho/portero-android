package app.portero

import app.portero.data.HttpStatusException
import app.portero.service.RetryPolicy
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {

    @Test
    fun `a rejected token stops the loop`() {
        for (code in listOf(401, 403)) {
            val decision = RetryPolicy.decide(HttpStatusException(code), RetryPolicy.MIN_MS)
            assertEquals(
                "http $code should stop the loop, not retry it",
                RetryPolicy.Decision.GiveUp,
                decision,
            )
        }
    }

    @Test
    fun `a block is waited out for as long as the server says`() {
        val decision = RetryPolicy.decide(
            HttpStatusException(429, retryAfterSeconds = 900),
            RetryPolicy.MIN_MS,
        )
        val wait = decision as RetryPolicy.Decision.Wait
        assertEquals(900_000L, wait.waitMs)
    }

    @Test
    fun `a block without Retry-After still waits a long time`() {
        val wait = RetryPolicy.decide(HttpStatusException(429), RetryPolicy.MIN_MS)
            as RetryPolicy.Decision.Wait
        assertEquals(RetryPolicy.MAX_MS, wait.waitMs)
    }

    // The header is a number from outside the phone. Believing it without limit
    // would let a server park the doorbell for a day.
    @Test
    fun `an absurd Retry-After is capped`() {
        val wait = RetryPolicy.decide(
            HttpStatusException(429, retryAfterSeconds = 86_400),
            RetryPolicy.MIN_MS,
        ) as RetryPolicy.Decision.Wait
        assertEquals(RetryPolicy.BLOCK_MAX_MS, wait.waitMs)
        assertTrue("the cap has to outlast a 15 minute block", wait.waitMs > 15 * 60 * 1_000L)
    }

    @Test
    fun `a negative Retry-After does not become an instant retry`() {
        val wait = RetryPolicy.decide(
            HttpStatusException(429, retryAfterSeconds = -5),
            RetryPolicy.MIN_MS,
        ) as RetryPolicy.Decision.Wait
        assertEquals(RetryPolicy.MIN_MS, wait.waitMs)
    }

    @Test
    fun `network failures double up to the cap`() {
        var backoff = RetryPolicy.MIN_MS
        val waits = mutableListOf<Long>()
        repeat(8) {
            val decision = RetryPolicy.decide(IOException("broken pipe"), backoff)
                as RetryPolicy.Decision.Wait
            waits += decision.waitMs
            backoff = decision.nextBackoff
        }
        assertEquals(
            listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L, 60_000L),
            waits,
        )
    }

    // 500 and friends are the service restarting, not a credential problem: the
    // phone has to come back on its own, and quickly.
    @Test
    fun `a server error is retried like a network failure`() {
        val wait = RetryPolicy.decide(HttpStatusException(500), RetryPolicy.MIN_MS)
            as RetryPolicy.Decision.Wait
        assertEquals(RetryPolicy.MIN_MS, wait.waitMs)
        assertEquals(2 * RetryPolicy.MIN_MS, wait.nextBackoff)
    }

    @Test
    fun `an unknown failure is retried rather than given up on`() {
        val decision = RetryPolicy.decide(null, RetryPolicy.MIN_MS)
        assertTrue("a null error must not stop the loop", decision is RetryPolicy.Decision.Wait)
    }
}
