package app.portero.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.portero.PorteroApp
import app.portero.R
import app.portero.data.QuickReplies
import app.portero.data.QuickReply
import app.portero.media.ReplyPreview
import app.portero.media.ReplyRecorder
import app.portero.media.TtsUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

/** "Respuestas rápidas" in Settings (#60): the list, each with its voice. */
@Composable
internal fun QuickRepliesCard() {
    val context = LocalContext.current
    val app = context.applicationContext as PorteroApp
    val scope = rememberCoroutineScope()
    val replies by app.settings.quickReplies.collectAsStateWithLifecycle(initialValue = QuickReplies.DEFAULTS)
    // Recordings live in files, not in the list: this makes the rows look again.
    var recordings by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<QuickReply?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf<String?>(null) }
    val noTts = stringResource(R.string.replies_no_tts)
    val previewFailed = stringResource(R.string.replies_preview_failed)

    DisposableEffect(Unit) { onDispose { ReplyPreview.stop() } }

    val listen: (QuickReply) -> Unit = { reply ->
        if (preparing == null) {
            preparing = reply.id
            scope.launch {
                try {
                    ReplyPreview.play(app.replyClips.clip(reply))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(context, if (e is TtsUnavailableException) noTts else previewFailed, Toast.LENGTH_LONG).show()
                } finally {
                    preparing = null
                }
            }
        }
    }

    SectionCard {
        Text(
            stringResource(R.string.replies_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        replies.forEach { reply ->
            val own = remember(reply.id, recordings) { app.replyClips.hasRecording(reply.id) }
            OptionRow(
                icon = null,
                title = reply.text,
                hint = stringResource(if (own) R.string.replies_own_voice else R.string.replies_synthetic_voice),
                onClick = {
                    isNew = false
                    editing = reply
                },
                trailing = {
                    IconButton(onClick = { listen(reply) }, enabled = preparing == null) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = stringResource(R.string.replies_listen))
                    }
                },
            )
            SectionDivider()
        }
        if (replies.size < QuickReplies.MAX) {
            OptionRow(
                icon = Icons.Filled.Add,
                title = stringResource(R.string.replies_add),
                hint = pluralStringResource(R.plurals.replies_add_hint, QuickReplies.MAX, QuickReplies.MAX),
                onClick = {
                    isNew = true
                    editing = QuickReply(UUID.randomUUID().toString(), "")
                },
                titleColor = MaterialTheme.colorScheme.primary,
                trailing = {},
            )
        }
    }

    editing?.let { reply ->
        ReplyDialog(
            reply = reply,
            isNew = isNew,
            hasRecording = remember(reply.id, recordings) { app.replyClips.hasRecording(reply.id) },
            preparing = preparing == reply.id,
            onRecorded = { ulaw ->
                app.replyClips.saveRecording(reply.id, ulaw)
                recordings++
            },
            onSynthetic = {
                app.replyClips.deleteRecording(reply.id)
                recordings++
            },
            onListen = { text -> listen(reply.copy(text = text)) },
            onSave = { text ->
                editing = null
                scope.launch {
                    val next = if (isNew) QuickReplies.add(replies, text, reply.id) else QuickReplies.edit(replies, reply.id, text)
                    app.settings.saveQuickReplies(next)
                    app.replyClips.prune(next)
                    recordings++
                }
            },
            onDelete = {
                editing = null
                scope.launch {
                    val next = QuickReplies.remove(replies, reply.id)
                    app.settings.saveQuickReplies(next)
                    app.replyClips.prune(next)
                    recordings++
                }
            },
            onDismiss = {
                // A new reply that was not saved keeps no recording behind.
                if (isNew) app.replyClips.deleteRecording(reply.id)
                editing = null
                recordings++
            },
        )
    }
}

@Composable
private fun ReplyDialog(
    reply: QuickReply,
    isNew: Boolean,
    hasRecording: Boolean,
    preparing: Boolean,
    onRecorded: (ByteArray) -> Unit,
    onSynthetic: () -> Unit,
    onListen: (String) -> Unit,
    onSave: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(reply.id) { mutableStateOf(reply.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.replies_edit_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(QuickReplies.MAX_TEXT) },
                    label = { Text(stringResource(R.string.replies_text_label)) },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                HoldToRecord(onRecorded)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onListen(text) }, enabled = !preparing && (text.isNotBlank() || hasRecording)) {
                        Text(stringResource(if (preparing) R.string.replies_preparing else R.string.replies_listen))
                    }
                    if (hasRecording) {
                        TextButton(onClick = onSynthetic) { Text(stringResource(R.string.replies_back_to_tts)) }
                    }
                }
                Text(
                    stringResource(if (hasRecording) R.string.replies_own_voice else R.string.replies_synthetic_voice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.replies_save))
            }
        },
        dismissButton = {
            Row {
                if (!isNew) {
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.replies_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.replies_cancel)) }
            }
        },
    )
}

/** Press and hold to record, release to keep it (at most [ReplyRecorder.MAX_MS]). */
@Composable
private fun HoldToRecord(onRecorded: (ByteArray) -> Unit) {
    val context = LocalContext.current
    val recorder = remember { ReplyRecorder() }
    var recording by remember { mutableStateOf(false) }
    val saved = stringResource(R.string.replies_recorded)
    val tooShort = stringResource(R.string.replies_too_short)
    val micFailed = stringResource(R.string.replies_mic_failed)
    val needMic = stringResource(R.string.replies_need_mic)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(context, needMic, Toast.LENGTH_LONG).show()
    }
    DisposableEffect(recorder) { onDispose { recorder.stop() } }

    val color = if (recording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondaryContainer
    val content = if (recording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondaryContainer
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        permission.launch(Manifest.permission.RECORD_AUDIO)
                        return@detectTapGestures
                    }
                    ReplyPreview.stop()
                    if (!recorder.start()) {
                        Toast.makeText(context, micFailed, Toast.LENGTH_SHORT).show()
                        return@detectTapGestures
                    }
                    recording = true
                    tryAwaitRelease()
                    recording = false
                    val clip = recorder.stop()
                    if (clip == null) {
                        Toast.makeText(context, tooShort, Toast.LENGTH_SHORT).show()
                    } else {
                        onRecorded(clip)
                        Toast.makeText(context, saved, Toast.LENGTH_SHORT).show()
                    }
                })
            }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Mic, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            if (recording) {
                stringResource(R.string.replies_recording, ReplyRecorder.MAX_MS / 1000)
            } else {
                stringResource(R.string.replies_record)
            },
            color = content,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}
