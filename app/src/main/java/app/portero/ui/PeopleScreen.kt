package app.portero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.portero.R
import app.portero.data.MotionConfig
import app.portero.data.PorteroApi
import app.portero.data.Server
import app.portero.data.StationPerson
import app.portero.data.maskCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private sealed interface PeopleUi {
    data object Loading : PeopleUi
    data class Loaded(val people: List<StationPerson>, val motion: MotionConfig?) : PeopleUi
    data class Error(val message: String) : PeopleUi
}

private sealed interface PeopleDialog {
    data object AddPerson : PeopleDialog
    data class AddCard(val person: StationPerson) : PeopleDialog
    data class DeletePerson(val person: StationPerson) : PeopleDialog
    data class DeleteCard(val person: StationPerson, val cardNo: String) : PeopleDialog
}

private val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val ErrorColor: Color @Composable get() = MaterialTheme.colorScheme.error

/** Manages the people and cards enrolled on the door station, and its motion detection. */
@Composable
fun PeopleScreen(
    api: PorteroApi,
    server: Server,
    onBack: () -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf<PeopleDialog?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val state by produceState<PeopleUi>(PeopleUi.Loading, server, reload) {
        value = PeopleUi.Loading
        value = runCatching {
            withContext(Dispatchers.IO) {
                val people = api.people(server)
                val motion = runCatching { api.motion(server) }.getOrNull()
                PeopleUi.Loaded(people, motion)
            }
        }.getOrElse { PeopleUi.Error(it.message ?: "") }
    }

    /** Runs one change on the station, then reloads the list. */
    fun change(work: () -> Unit) {
        busy = true
        message = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { work() } }
                .onFailure { message = it.message ?: "" }
            busy = false
            dialog = null
            reload += 1
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onBackground)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.people_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (server.name.isNotBlank()) {
                    Text(server.name, color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton(onClick = { dialog = PeopleDialog.AddPerson }, enabled = !busy) {
                Icon(Icons.Filled.PersonAdd, stringResource(R.string.people_add_person), tint = MaterialTheme.colorScheme.onBackground)
            }
            IconButton(onClick = { reload += 1 }) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground)
            }
        }

        message?.let {
            Text(stringResource(R.string.people_failed, it), color = ErrorColor, modifier = Modifier.padding(16.dp))
        }

        when (val ui = state) {
            PeopleUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            is PeopleUi.Error -> Text(
                stringResource(R.string.people_error, ui.message),
                color = ErrorColor,
                modifier = Modifier.padding(16.dp),
            )

            is PeopleUi.Loaded -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                ui.motion?.let { motion ->
                    item {
                        MotionCard(motion, enabled = !busy) { next -> change { api.setMotion(server, next) } }
                    }
                }
                if (ui.people.isEmpty()) {
                    item { Text(stringResource(R.string.people_empty), color = Muted) }
                }
                items(ui.people, key = { it.employeeNo }) { person ->
                    PersonCard(
                        person = person,
                        enabled = !busy,
                        onAddCard = { dialog = PeopleDialog.AddCard(person) },
                        onDeleteCard = { dialog = PeopleDialog.DeleteCard(person, it) },
                        onDelete = { dialog = PeopleDialog.DeletePerson(person) },
                    )
                }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        PeopleDialog.AddPerson -> AddPersonDialog(
            busy = busy,
            onDismiss = { dialog = null },
            onSave = { name, validTo -> change { api.addPerson(server, name, validTo) } },
        )
        is PeopleDialog.AddCard -> AddCardDialog(
            api = api,
            server = server,
            person = d.person,
            busy = busy,
            onDismiss = { dialog = null },
            onSave = { card -> change { api.addCard(server, d.person.employeeNo, card) } },
        )
        is PeopleDialog.DeletePerson -> ConfirmDialog(
            text = stringResource(R.string.people_confirm_delete_person, d.person.name),
            busy = busy,
            onDismiss = { dialog = null },
            onConfirm = { change { api.deletePerson(server, d.person.employeeNo) } },
        )
        is PeopleDialog.DeleteCard -> ConfirmDialog(
            text = stringResource(R.string.people_confirm_delete_card, maskCard(d.cardNo), d.person.name),
            busy = busy,
            onDismiss = { dialog = null },
            onConfirm = { change { api.deleteCard(server, d.cardNo) } },
        )
    }
}

@Composable
private fun MotionCard(motion: MotionConfig, enabled: Boolean, onChange: (MotionConfig) -> Unit) {
    var sensitivity by remember(motion) { mutableStateOf(motion.sensitivity.toFloat()) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.people_motion), color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.people_motion_help), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = motion.enabled,
                enabled = enabled,
                onCheckedChange = { onChange(motion.copy(enabled = it)) },
            )
        }
        Text(
            stringResource(R.string.people_sensitivity, sensitivity.roundToInt()),
            color = Muted,
            style = MaterialTheme.typography.bodySmall,
        )
        Slider(
            value = sensitivity,
            onValueChange = { sensitivity = it },
            onValueChangeFinished = {
                val level = sensitivity.roundToInt()
                if (level != motion.sensitivity) onChange(motion.copy(sensitivity = level))
            },
            valueRange = 1f..6f,
            steps = 4,
            enabled = enabled,
        )
    }
}

@Composable
private fun PersonCard(
    person: StationPerson,
    enabled: Boolean,
    onAddCard: () -> Unit,
    onDeleteCard: (String) -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(person.name.ifBlank { person.employeeNo }, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium)
                Text(
                    listOf("#" + person.employeeNo, person.validity).filter { it.isNotBlank() }.joinToString(" · "),
                    color = Muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = onDelete, enabled = enabled) {
                Icon(Icons.Filled.Delete, stringResource(R.string.people_delete_person), tint = ErrorColor)
            }
        }
        person.cards.forEach { card ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CreditCard, null, tint = Muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(maskCard(card), color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                IconButton(onClick = { onDeleteCard(card) }, enabled = enabled) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.people_delete_card), tint = Muted)
                }
            }
        }
        OutlinedButton(onClick = onAddCard, enabled = enabled) {
            Text(stringResource(R.string.people_add_card))
        }
    }
}

@Composable
private fun AddPersonDialog(busy: Boolean, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var until by remember { mutableStateOf("") }
    val untilOk = until.isBlank() || Regex("""\d{4}-\d{2}-\d{2}""").matches(until.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.people_add_person)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(32) },
                    label = { Text(stringResource(R.string.people_name)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = until,
                    onValueChange = { until = it },
                    label = { Text(stringResource(R.string.people_until)) },
                    placeholder = { Text("2026-12-31") },
                    isError = !untilOk,
                    supportingText = { Text(stringResource(R.string.people_until_help)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && name.isNotBlank() && untilOk,
                onClick = { onSave(name.trim(), if (until.isBlank()) "" else until.trim() + "T23:59:59") },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun AddCardDialog(
    api: PorteroApi,
    server: Server,
    person: StationPerson,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var card by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }
    var readError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val cardOk = Regex("[A-Za-z0-9]{1,32}").matches(card)
    AlertDialog(
        onDismissRequest = { if (!reading) onDismiss() },
        title = { Text(stringResource(R.string.people_add_card_for, person.name)) },
        text = {
            Column {
                Button(
                    enabled = !reading && !busy,
                    onClick = {
                        reading = true
                        readError = null
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { api.captureCard(server) } }
                                .onSuccess { card = it }
                                .onFailure { readError = it.message ?: "" }
                            reading = false
                        }
                    },
                ) { Text(stringResource(R.string.people_read_card)) }
                if (reading) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.people_reading))
                    }
                }
                readError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = ErrorColor)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = card,
                    onValueChange = { card = it.filter(Char::isLetterOrDigit).take(32) },
                    label = { Text(stringResource(R.string.people_card_number)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && !reading && cardOk, onClick = { onSave(card) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !reading, onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun ConfirmDialog(text: String, busy: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onConfirm) {
                Text(stringResource(R.string.action_delete), color = ErrorColor)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
