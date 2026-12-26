package app.portero

import app.portero.data.PorteroApi
import app.portero.data.Server
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class SseClosedTest {
    /**
     * The server ends the stream cleanly (restart, proxy): the flow has to end
     * so the listener reconnects. It used to wait forever and the phone stopped
     * ringing for the rest of the afternoon (#96).
     */
    @Test
    fun aStreamTheServerClosesEndsTheFlow() {
        val socket = ServerSocket(0)
        thread(isDaemon = true) {
            socket.accept().use { conn ->
                val reader = conn.getInputStream().bufferedReader()
                while (reader.readLine()?.isNotEmpty() == true) Unit
                val out = conn.getOutputStream()
                out.write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n" +
                        "data: {\"call\":\"idle\"}\n\n").toByteArray(),
                )
                out.flush()
            }
        }
        val server = Server(name = "t", baseUrl = "http://127.0.0.1:${socket.localPort}", token = "x")
        var hung = false
        runBlocking {
            try {
                withTimeout(5_000) { PorteroApi().events(server).toList() }
            } catch (e: TimeoutCancellationException) {
                hung = true
            } catch (e: Exception) {
                // Ending with an error is fine: the loop retries on it.
            }
        }
        socket.close()
        assertFalse("the flow kept waiting after the server closed the stream", hung)
    }
}
