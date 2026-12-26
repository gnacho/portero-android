package app.portero.media

import app.portero.data.HttpStatusException

/** Where a quick reply (#60) is on its way to the door. */
sealed interface ReplyState {
    data object Idle : ReplyState

    /** Building the clip: synthesis, or reading the recording, and closing the mic. */
    data class Preparing(val id: String) : ReplyState

    /** The clip is going through /api/talk; the microphone stays off. */
    data class Playing(val id: String) : ReplyState

    /** 409: somebody else is on the intercom. */
    data object Busy : ReplyState

    data class Failed(val reason: String) : ReplyState

    data object Cancelled : ReplyState

    val active: Boolean get() = this is Preparing || this is Playing
}

sealed interface ReplyEvent {
    data class Pick(val id: String) : ReplyEvent

    /** The clip is ready and the channel is free of the microphone. */
    data object Ready : ReplyEvent

    /** The door took the whole clip. */
    data object Sent : ReplyEvent

    data object ChannelBusy : ReplyEvent

    data class Error(val reason: String) : ReplyEvent

    /** The call ended, the user hung up or left the screen. */
    data object Cancel : ReplyEvent
}

object ReplyMachine {

    /** The next state; an event that does not fit the current one changes nothing. */
    fun next(state: ReplyState, event: ReplyEvent): ReplyState = when (event) {
        is ReplyEvent.Pick -> if (state.active) state else ReplyState.Preparing(event.id)
        ReplyEvent.Ready -> if (state is ReplyState.Preparing) ReplyState.Playing(state.id) else state
        ReplyEvent.Sent -> if (state is ReplyState.Playing) ReplyState.Idle else state
        ReplyEvent.ChannelBusy -> if (state.active) ReplyState.Busy else state
        is ReplyEvent.Error -> if (state.active) ReplyState.Failed(event.reason) else state
        ReplyEvent.Cancel -> if (state.active) ReplyState.Cancelled else state
    }

    /** What the end of the talk request means for the reply. */
    fun outcome(error: Throwable?): ReplyEvent = when {
        error == null -> ReplyEvent.Sent
        (error as? HttpStatusException)?.isChannelBusy == true -> ReplyEvent.ChannelBusy
        error.message == "Canceled" -> ReplyEvent.Cancel
        else -> ReplyEvent.Error(error.message ?: error::class.simpleName ?: "error")
    }
}
