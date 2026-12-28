package app.portero.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.portero.R
import app.portero.data.DoorBadge
import app.portero.data.DoorStatus
import app.portero.data.QuickReply
import app.portero.data.WiboxState
import app.portero.media.ReplyState
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.time.Instant
import java.util.Date

data class CallUiState(
    val callState: String = "unknown",
    val ringing: Boolean = false,
    val microphone: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val door: DoorStatus? = null,
    val lastAlert: String? = null,
    val wibox: WiboxState? = null,
    /** Wi-Box: the last open was refused because the doorbell sleeps. */
    val asleep: Boolean = false,
    /** Quick reply on its way to the door (#60). */
    val reply: ReplyState = ReplyState.Idle,
)

/** Door mode and contact as one line; null when the device sends no door data. */
fun doorLabel(door: DoorStatus?): String? = door?.let {
    when {
        it.alwaysOpen -> "Puerta abierta (fija)"
        it.isOpen -> "Puerta abierta"
        else -> "Puerta cerrada"
    }
}

// callStateLabel keeps the device vocabulary out of the interface: the doorbell
// reports idle, ringing and onCall, which are not words for a user to read.
@StringRes
fun callStateLabel(raw: String): Int = when (raw) {
    "ringing" -> R.string.state_ringing
    "onCall" -> R.string.state_on_call
    "idle" -> R.string.state_idle
    else -> R.string.state_unknown
}

/** "Hablando, 0:31": minutes are not padded, seconds are. */
fun talkClock(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private val Reject = Color(0xFFC62828)
private val Ink = Color(0xFF141C2E)

/**
 * The call, painted in the colour of the door that rings so two doors cannot be
 * confused at a glance. Stays on its own colours in light and dark themes: it
 * sits on live video and must read the same over the lock screen.
 */
@Composable
fun CallScreen(
    title: String,
    badge: DoorBadge,
    url: String,
    token: String,
    state: CallUiState,
    ringing: Boolean,
    onAnswer: () -> Unit,
    onReject: () -> Unit,
    onHangup: () -> Unit,
    onToggleMic: () -> Unit,
    onOpenDoor: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    simulated: Boolean = false,
    canTalk: Boolean = true,
    others: List<Door> = emptyList(),
    onAttend: (Door) -> Unit = {},
    sleeps: Boolean = false,
    still: Snapshot? = null,
    onOpenWhenAwake: () -> Unit = {},
    speaker: Boolean = true,
    headset: Boolean = false,
    onToggleSpeaker: () -> Unit = {},
    replies: List<QuickReply> = emptyList(),
    onReply: (QuickReply) -> Unit = {},
    limited: Boolean = false,
) {
    val color = Color(badge.argb)
    // Live video wakes a sleeping door, which takes minutes and keeps it busy:
    // that waits for a tap instead of starting on its own.
    // A token that may only open cannot watch at all: it gets the last picture.
    var watching by remember { mutableStateOf(!sleeps && !limited) }
    // The door's microphone stays silent until the call is answered here: a
    // ring lights up the screen, it does not open the street to the room.
    // Answering is the doorbell's button, never an automatic volume.
    var answeredHere by remember { mutableStateOf(false) }
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val inFront = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val talking = !ringing && (state.microphone || state.callState == "onCall")
    var since by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(talking) { since = if (talking) System.currentTimeMillis() else null }
    val elapsed by produceState(0L, since) {
        val start = since ?: return@produceState
        while (true) {
            value = (System.currentTimeMillis() - start) / 1000
            delay(1_000)
        }
    }

    Column(modifier.fillMaxSize().background(color)) {
      // Header, video and notes scroll; the swipe and the buttons stay at the
      // bottom where the thumb is, as on a phone call.
      Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        others.firstOrNull()?.let { other ->
            AlsoRinging(other, onAttend = { onAttend(other) })
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 16.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.Top)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = Color.White)
            }
            BigPlate(badge)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        ringing && simulated -> stringResource(R.string.call_test_heading)
                        ringing -> stringResource(R.string.call_heading_ringing)
                        talking -> stringResource(R.string.call_heading_talking, talkClock(elapsed))
                        else -> stringResource(callStateLabel(state.callState))
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    title,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            if (watching) {
                ZoomableBox(Modifier.fillMaxSize()) {
                    PlayerSurface(
                        url = url,
                        token = token,
                        communication = state.microphone,
                        muted = !doorAudioAudible(answeredHere, inForeground = inFront),
                    )
                }
                if (!simulated) RecordControl(url, token, Modifier.align(Alignment.TopStart))
            } else {
                StillWithLive(still, onLive = { watching = true }, live = !limited)
            }
        }

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            val wibox = state.wibox
            val lines = listOfNotNull(
                state.message,
                doorLabel(state.door),
                state.lastAlert,
                wibox?.let { lastOpenLine(it) },
                if (sleeps && watching && wibox?.live != true) stringResource(R.string.call_waking) else null,
                if (wibox?.opening == true) stringResource(R.string.door_will_open) else null,
            )
            lines.forEach {
                Text(it, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
            }
            if (state.asleep && wibox?.opening != true) {
                Text(
                    stringResource(R.string.call_asleep_hint),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Button(
                    onClick = onOpenWhenAwake,
                    enabled = !state.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Ink),
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(stringResource(R.string.door_open_when_awake), fontWeight = FontWeight.SemiBold) }
            }
            if (!canTalk) {
                Text(
                    stringResource(if (limited) R.string.door_open_only_hint else R.string.call_listen_only),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        }

      }

        // Nobody is at the door on a test ring, and a door without talk cannot play it.
        if (!simulated && canTalk && replies.isNotEmpty()) {
            QuickReplyButton(
                replies = replies,
                playing = state.reply.active,
                enabled = !state.busy,
                onReply = onReply,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        }

        SwipeToOpen(
            label = stringResource(if (state.busy) R.string.door_opening else R.string.door_swipe),
            color = lerp(color, Color.Black, 0.35f),
            busy = state.busy,
            onOpen = onOpenDoor,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (limited) {
                // Nothing to answer or reject with this token: only open, or leave.
                CallButton(stringResource(R.string.call_dismiss), Icons.Filled.CallEnd, Reject, Color.White, true, onClose, Modifier.weight(1f))
            } else if (ringing) {
                CallButton(stringResource(R.string.call_reject), Icons.Filled.CallEnd, Reject, Color.White, !state.busy || simulated, onReject, Modifier.weight(1f))
                CallButton(
                    stringResource(if (canTalk) R.string.call_answer else R.string.call_listen),
                    if (canTalk) Icons.Filled.Call else Icons.AutoMirrored.Filled.VolumeUp,
                    Color.White,
                    Ink,
                    // A reply that is playing has already answered.
                    (!state.busy && !state.reply.active) || simulated,
                    {
                        answeredHere = true
                        onAnswer()
                    },
                    Modifier.weight(1f),
                )
            } else {
                if (canTalk) {
                    CallButton(
                        stringResource(if (state.microphone) R.string.call_heard else R.string.call_muted),
                        if (state.microphone) Icons.Filled.Mic else Icons.Filled.MicOff,
                        if (state.microphone) Color.White else Color.White.copy(alpha = 0.18f),
                        if (state.microphone) Ink else Color.White,
                        !state.reply.active,
                        onToggleMic,
                        Modifier.weight(1f),
                    )
                }
                // With a headset on, the audio goes there and this has nothing to switch.
                if (state.microphone && !headset) {
                    CallButton(
                        stringResource(if (speaker) R.string.call_speaker else R.string.call_earpiece),
                        if (speaker) Icons.AutoMirrored.Filled.VolumeUp else Icons.Filled.PhoneInTalk,
                        Color.White.copy(alpha = 0.18f),
                        Color.White,
                        true,
                        onToggleSpeaker,
                        Modifier.weight(1f),
                    )
                }
                CallButton(stringResource(R.string.call_hangup), Icons.Filled.CallEnd, Reject, Color.White, true, onHangup, Modifier.weight(1f))
            }
        }
    }
}

/**
 * Whether the doorbell's microphone may be heard on the phone. Only after
 * answering on this screen: a ring lights up and stays silent until then, and
 * the player already mutes itself whenever the app is not in front.
 */
internal fun doorAudioAudible(answeredHere: Boolean, inForeground: Boolean): Boolean =
    answeredHere && inForeground

/** "Mensaje": the quick replies (#60) in a menu, or what is playing now. */
@Composable
private fun QuickReplyButton(
    replies: List<QuickReply>,
    playing: Boolean,
    enabled: Boolean,
    onReply: (QuickReply) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        Button(
            onClick = { open = true },
            enabled = enabled && !playing,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White.copy(alpha = 0.18f),
                contentColor = Color.White,
                disabledContainerColor = Color.White.copy(alpha = 0.12f),
                disabledContentColor = Color.White.copy(alpha = 0.85f),
            ),
        ) {
            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(if (playing) R.string.reply_playing else R.string.reply_button),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            replies.forEach { reply ->
                DropdownMenuItem(
                    text = { Text(reply.text) },
                    onClick = {
                        open = false
                        onReply(reply)
                    },
                )
            }
        }
    }
}

/** Local clock time of a server timestamp, or null when it does not parse. */
internal fun clockOf(iso: String): String? = runCatching {
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date.from(Instant.parse(iso)))
}.getOrNull()

@Composable
private fun lastOpenLine(wibox: WiboxState): String? {
    val open = wibox.lastOpen ?: return null
    val at = clockOf(open.at) ?: return null
    return if (open.ok) {
        stringResource(R.string.call_last_open_ok, at)
    } else {
        stringResource(R.string.call_last_open_failed, at, open.error)
    }
}

/** The last picture with its time, and the button that starts live video. */
@Composable
private fun StillWithLive(still: Snapshot?, onLive: () -> Unit, live: Boolean = true) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (still != null) {
            Image(
                bitmap = still.bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                stringResource(R.string.door_image_at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(still.takenAt))),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x99000000))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (live) {
            Button(
                onClick = onLive,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Ink),
            ) { Text(stringResource(R.string.call_live), fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** The door's plate, large and inverted: white tile, label in the door colour. */
@Composable
private fun BigPlate(badge: DoorBadge) {
    Box(
        Modifier
            .size(72.dp)
            .border(3.dp, Color.White, RoundedCornerShape(18.dp))
            .padding(5.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            badge.label,
            color = Color(badge.argb),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** A second door rings while this one is on screen. */
@Composable
private fun AlsoRinging(other: Door, onAttend: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(other.badge.argb))
            .border(2.dp, Color.White, RoundedCornerShape(14.dp))
            .clickable(onClick = onAttend)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgePlate(other.badge, Modifier.size(28.dp).border(1.5.dp, Color.White, RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.call_also_ringing, other.title),
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            stringResource(R.string.call_attend),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            textDecoration = TextDecoration.Underline,
        )
    }
}

@Composable
private fun CallButton(
    label: String,
    icon: ImageVector,
    container: Color,
    content: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.height(60.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container.copy(alpha = 0.5f),
            disabledContentColor = content.copy(alpha = 0.7f),
        ),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
