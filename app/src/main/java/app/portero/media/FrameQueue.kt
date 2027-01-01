package app.portero.media

import java.util.concurrent.LinkedBlockingQueue

/**
 * The audio of one talk, from the recorder to the request. It keeps the latest
 * frames when the network is slow, and its end always gets through.
 */
class FrameQueue(capacity: Int = 64) {

    private val frames = LinkedBlockingQueue<ByteArray>(capacity)

    fun add(frame: ByteArray) {
        while (!frames.offer(frame)) frames.poll()
    }

    fun end() = add(END)

    /** Waits for the next frame; null once the talk has ended. */
    fun next(): ByteArray? = frames.take().takeIf { it.isNotEmpty() }

    private companion object {
        val END = ByteArray(0)
    }
}
