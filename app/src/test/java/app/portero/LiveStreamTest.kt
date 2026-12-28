package app.portero

import app.portero.data.LiveEvent
import app.portero.data.PorteroApi
import app.portero.data.Server
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class LiveStreamTest {
    /**
     * One stream carries both feeds, each frame tagged with its kind. State
     * frames land as State and alert frames as Alert, in order.
     */
    @Test
    fun oneStreamDeliversStateAndAlertFramesInOrder() {
        val socket = ServerSocket(0)
        thread(isDaemon = true) {
            socket.accept().use { conn ->
                val reader = conn.getInputStream().bufferedReader()
                while (reader.readLine()?.isNotEmpty() == true) Unit
                val out = conn.getOutputStream()
                val body = buildString {
                    append("event: state\n")
                    append("data: {\"call\":\"ringing\",\"online\":true}\n\n")
                    append(": keepalive\n\n")
                    append("event: alert\n")
                    append("data: {\"type\":\"AccessControllerEvent\",\"major\":5,\"minor\":21}\n\n")
                    append("event: state\n")
                    append("data: {\"call\":\"idle\"}\n\n")
                }
                out.write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n" + body).toByteArray(),
                )
                out.flush()
            }
        }
        val server = Server(name = "t", baseUrl = "http://127.0.0.1:${socket.localPort}", token = "x")
        val events = runBlocking { PorteroApi().stream(server).take(3).toList() }
        socket.close()

        assertEquals(3, events.size)
        val first = events[0] as LiveEvent.State
        assertEquals("ringing", first.state.call)
        assertTrue(first.state.online)
        val second = events[1] as LiveEvent.Alert
        assertEquals(5, second.alert.major)
        assertEquals(21, second.alert.minor)
        assertEquals("idle", (events[2] as LiveEvent.State).state.call)
    }

    /** A server without /api/stream answers 404, which the caller reads as "fall back". */
    @Test
    fun aServerWithoutTheStreamAnswers404() {
        val socket = ServerSocket(0)
        thread(isDaemon = true) {
            socket.accept().use { conn ->
                val reader = conn.getInputStream().bufferedReader()
                while (reader.readLine()?.isNotEmpty() == true) Unit
                conn.getOutputStream().write(
                    "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(),
                )
                conn.getOutputStream().flush()
            }
        }
        val server = Server(name = "t", baseUrl = "http://127.0.0.1:${socket.localPort}", token = "x")
        var code = 0
        runBlocking {
            try {
                PorteroApi().stream(server).take(1).toList()
            } catch (e: app.portero.data.HttpStatusException) {
                code = e.code
            }
        }
        socket.close()
        assertEquals(404, code)
    }
}
