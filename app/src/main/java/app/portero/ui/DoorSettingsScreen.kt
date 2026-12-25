package app.portero.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.portero.PorteroApp
import app.portero.R
import app.portero.data.Capabilities
import app.portero.data.DoorBadge
import app.portero.data.DoorCapabilities
import app.portero.data.MotionConfig
import app.portero.data.Server
import app.portero.data.ShareLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What a door found while adding it: its capabilities and how many devices. */
private data class Found(val caps: DoorCapabilities, val devices: Int)

/**
 * Settings of one door, or the form that adds one. Adding asks for the server
 * first and only offers the plate and "Guardar puerta" once the server answered,
 * showing what it found.
 */
@Composable
fun DoorSettingsScreen(
    initial: Server,
    index: Int,
    isNew: Boolean,
    takenColors: Set<Int> = emptySet(),
    onCancel: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as PorteroApp
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(initial.name) }
    var url by remember { mutableStateOf(initial.baseUrl) }
    var token by remember { mutableStateOf(initial.token) }
    var adminToken by remember { mutableStateOf(initial.adminToken) }
    var badge by remember { mutableStateOf(initial.badge) }
    // A new door starts on the first colour no other door wears.
    var color by remember {
        mutableIntStateOf(
            if (isNew && initial.color < 0) DoorBadge.PALETTE.indices.firstOrNull { it !in takenColors } ?: -1 else initial.color,
        )
    }
    var ring by remember { mutableStateOf(initial.ring) }
    var found by remember { mutableStateOf<Found?>(null) }
    var caps by remember { mutableStateOf(if (isNew) null else Capabilities.of(initial)) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun edited(): Server = initial.copy(
        name = name.trim(),
        baseUrl = url.trim(),
        token = token.trim(),
        adminToken = adminToken.trim(),
        badge = badge.trim(),
        color = color,
        ring = ring,
    )

    // An existing door asks again, in case the server changed since start.
    LaunchedEffect(initial) {
        if (!isNew && initial.configured) {
            runCatching { withContext(Dispatchers.IO) { app.api.capabilities(initial) } }
                .onSuccess { Capabilities.put(initial, it); caps = it }
        }
    }

    /** Checks the server: devices answer means the token works; then its capabilities. */
    suspend fun probe(server: Server): Found? {
        error = null
        return runCatching {
            withContext(Dispatchers.IO) {
                val devices = app.api.devices(server).size
                val c = runCatching { app.api.capabilities(server) }.getOrDefault(DoorCapabilities.defaults(server))
                Found(c, devices)
            }
        }.onFailure { error = it.message ?: "" }.getOrNull()
    }

    fun save() {
        busy = true
        scope.launch {
            val server = edited()
            // Only a new address or token needs the server to answer again.
            val needsProbe = isNew && found == null || server.connection() != initial.connection()
            val result = if (needsProbe) probe(server) else found ?: Found(caps ?: Capabilities.of(server), -1)
            if (result != null) {
                Capabilities.put(server, result.caps)
                if (isNew) app.settings.upsert(server) else app.settings.replace(initial.baseUrl, server)
                onSaved()
            }
            busy = false
        }
    }

    val preview = DoorBadge.of(edited(), index)
    val showDoor = !isNew || found != null

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancel) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onBackground)
            }
            Text(
                stringResource(if (isNew) R.string.settings_add_door else R.string.door_settings),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
        }

        if (isNew && found == null) {
            Text(
                stringResource(R.string.settings_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
            ServerFields(url, { url = it }, token, { token = it }, adminToken, { adminToken = it })
        }

        found?.let { f ->
            Spacer(Modifier.height(12.dp))
            SectionCard {
                OptionRow(
                    icon = Icons.Filled.CheckCircle,
                    title = stringResource(R.string.settings_found, typeLabel(f.caps.type)),
                    hint = stringResource(R.string.settings_connected, f.devices),
                    onClick = null,
                    titleColor = MaterialTheme.colorScheme.primary,
                    trailing = {},
                )
            }
        }

        if (showDoor) {
            SectionTitle(stringResource(R.string.settings_door_section))
            SectionCard {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.settings_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BadgePlate(preview, Modifier.size(48.dp))
                        Spacer(Modifier.width(12.dp))
                        OutlinedTextField(
                            value = badge,
                            onValueChange = { badge = it.take(DoorBadge.MAX_LABEL) },
                            label = { Text(stringResource(R.string.settings_badge)) },
                            placeholder = { Text((index + 1).toString()) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.settings_color), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DoorBadge.PALETTE.forEachIndexed { i, argb ->
                            val selected = preview.colorIndex == i
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .background(Color(argb), CircleShape)
                                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                    .clickable { color = i },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // A door that cannot tell a ring (Wi-Box) has nothing to ring here:
            // the switch goes, and the door is saved with it off.
            val known = found?.caps ?: caps
            val canRing = known?.has(DoorCapabilities.RING) != false
            LaunchedEffect(canRing) { if (!canRing) ring = false }
            val c = caps
            val motion = !isNew && c != null && c.hasMotion && initial.admin
            if (canRing || motion) {
                SectionTitle(stringResource(R.string.settings_phone_section))
                SectionCard {
                    if (canRing) {
                        OptionRow(
                            icon = Icons.Filled.Notifications,
                            title = stringResource(R.string.settings_ring_here),
                            hint = stringResource(if (ring) R.string.settings_ring_here_on else R.string.settings_ring_here_off),
                            onClick = { ring = !ring },
                            trailing = { Switch(checked = ring, onCheckedChange = { ring = it }) },
                        )
                    }
                    if (motion) {
                        if (canRing) SectionDivider()
                        MotionSection(initial)
                    }
                }
            }

            (found?.caps ?: caps)?.let { c ->
                SectionTitle(stringResource(R.string.settings_can_do))
                SectionCard {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        DoorCapabilities.ALL.forEach { cap ->
                            val ok = c.has(cap)
                            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (ok) Icons.Filled.Check else Icons.Filled.Close,
                                    contentDescription = null,
                                    tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    capabilityLabel(cap),
                                    color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        if (c.type == DoorCapabilities.TYPE_HIKVISION && !c.admin && !c.hasCards) {
                            Text(
                                stringResource(R.string.settings_cards_need_admin),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                            )
                        }
                    }
                }
            }

            if (!isNew) {
                SectionTitle(stringResource(R.string.settings_server))
                SectionCard {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        ServerFields(url, { url = it }, token, { token = it }, adminToken, { adminToken = it })
                        Spacer(Modifier.height(12.dp))
                    }
                    if (initial.configured) {
                        val chooserTitle = stringResource(R.string.share_server)
                        SectionDivider()
                        OptionRow(
                            icon = Icons.Filled.Share,
                            title = stringResource(R.string.share_server),
                            hint = stringResource(R.string.share_server_help),
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND)
                                    .setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, ShareLink.build(initial))
                                context.startActivity(Intent.createChooser(send, chooserTitle))
                            },
                        )
                    }
                }
            }
        }

        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.settings_error, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(20.dp))
        Button(
            enabled = !busy && url.isNotBlank() && token.isNotBlank(),
            onClick = {
                if (isNew && found == null) {
                    busy = true
                    scope.launch {
                        found = probe(edited())
                        busy = false
                    }
                } else {
                    save()
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(
                stringResource(
                    when {
                        busy -> R.string.settings_checking
                        isNew && found == null -> R.string.settings_check
                        isNew -> R.string.settings_save_door
                        else -> R.string.action_save
                    },
                ),
            )
        }
        if (!isNew) {
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_remove_door), color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.settings_remove_confirm, initial.name.ifBlank { initial.baseUrl })) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        app.settings.remove(initial.baseUrl)
                        onSaved()
                    }
                }) { Text(stringResource(R.string.settings_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun ServerFields(
    url: String,
    onUrl: (String) -> Unit,
    token: String,
    onToken: (String) -> Unit,
    adminToken: String,
    onAdminToken: (String) -> Unit,
) {
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = url,
        onValueChange = onUrl,
        label = { Text(stringResource(R.string.settings_url)) },
        placeholder = { Text("https://portero.example.org") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(10.dp))
    TokenField(value = token, onValueChange = onToken, label = stringResource(R.string.settings_token))
    Spacer(Modifier.height(10.dp))
    TokenField(
        value = adminToken,
        onValueChange = onAdminToken,
        label = stringResource(R.string.settings_admin_token),
        help = stringResource(R.string.settings_admin_token_help),
    )
}

/** Motion detection on the station: applied at once, it is a setting of the door itself. */
@Composable
private fun MotionSection(server: Server) {
    val app = LocalContext.current.applicationContext as PorteroApp
    val scope = rememberCoroutineScope()
    var motion by remember { mutableStateOf<MotionConfig?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(server) {
        runCatching { withContext(Dispatchers.IO) { app.api.motion(server) } }
            .onSuccess { motion = it }
            .onFailure { failed = it.message ?: "" }
    }
    fun change(next: MotionConfig) {
        busy = true
        failed = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { app.api.setMotion(server, next) } }
                .onSuccess { motion = it }
                .onFailure { failed = it.message ?: "" }
            busy = false
        }
    }
    val current = motion
    var sensitivity by remember(current) { mutableFloatStateOf((current?.sensitivity ?: 3).toFloat()) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.people_motion), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.people_motion_help), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = current?.enabled == true,
                enabled = current != null && !busy,
                onCheckedChange = { on -> current?.let { change(it.copy(enabled = on)) } },
            )
        }
        if (current?.enabled == true) {
            Text(
                stringResource(R.string.people_sensitivity, sensitivity.roundToInt()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            Slider(
                value = sensitivity,
                onValueChange = { sensitivity = it },
                onValueChangeFinished = {
                    val level = sensitivity.roundToInt()
                    if (level != current.sensitivity) change(current.copy(sensitivity = level))
                },
                valueRange = 1f..6f,
                steps = 4,
                enabled = !busy,
            )
        }
        failed?.let { Text(stringResource(R.string.people_failed, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun typeLabel(type: String): String = when (type) {
    DoorCapabilities.TYPE_HOME_ASSISTANT -> stringResource(R.string.type_home_assistant)
    DoorCapabilities.TYPE_HIKVISION -> stringResource(R.string.type_hikvision)
    DoorCapabilities.TYPE_FERMAX_WIBOX -> stringResource(R.string.type_fermax_wibox)
    else -> type
}

@Composable
private fun capabilityLabel(cap: String): String = stringResource(
    when (cap) {
        DoorCapabilities.RING -> R.string.cap_ring
        DoorCapabilities.OPEN -> R.string.cap_open
        DoorCapabilities.DOOR_STATE -> R.string.cap_door_state
        DoorCapabilities.KEEP_OPEN -> R.string.cap_keep_open
        DoorCapabilities.VIDEO -> R.string.cap_video
        DoorCapabilities.LISTEN -> R.string.cap_listen
        DoorCapabilities.TALK -> R.string.cap_talk
        DoorCapabilities.ANSWER -> R.string.cap_answer
        DoorCapabilities.HISTORY -> R.string.cap_history
        DoorCapabilities.MOTION -> R.string.cap_motion
        else -> R.string.cap_cards
    },
)
