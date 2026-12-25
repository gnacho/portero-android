package app.portero.ui

import android.provider.Settings
import androidx.compose.material.icons.filled.NotificationsOff
import app.portero.service.CallService
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import app.portero.data.DoorBadge
import app.portero.ui.theme.Appearance
import app.portero.data.ShareLink
import androidx.compose.material3.OutlinedButton
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.portero.PorteroApp
import app.portero.data.Server
import app.portero.update.UpdateUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.portero.R

@Composable
fun SettingsScreen(
    servers: List<Server>,
    onBack: (() -> Unit)?,
    onChanged: () -> Unit,
    updateState: UpdateUiState,
    onCheckUpdates: () -> Unit,
    onShowUpdate: () -> Unit,
    onSetup: () -> Unit,
    appearance: Appearance = Appearance.SYSTEM,
    onAppearance: (Appearance) -> Unit = {},
    addNew: Boolean = false,
    onAddConsumed: () -> Unit = {},
    edit: Server? = null,
    onEditConsumed: () -> Unit = {},
) {
    var editing by remember { mutableStateOf<Server?>(null) }
    // The "+" on the doors screen lands here straight in the add form.
    LaunchedEffect(addNew) {
        if (addNew) {
            editing = Server()
            onAddConsumed()
        }
    }
    // The settings button of a door opens its editor directly.
    LaunchedEffect(edit) {
        if (edit != null) {
            editing = edit
            onEditConsumed()
        }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (editing != null) {
        ServerEditor(
            initial = editing!!,
            onCancel = { editing = null },
            onSaved = {
                editing = null
                onChanged()
            },
        )
        return
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onBackground)
                }
            }
            Text(
                stringResource(R.string.nav_settings),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { editing = Server() }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.settings_add), tint = MaterialTheme.colorScheme.onBackground)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.settings_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(servers, key = { _, it -> it.baseUrl }) { index, server ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable { editing = server }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BadgePlate(DoorBadge.of(server, index))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(server.name.ifBlank { server.baseUrl }, color = MaterialTheme.colorScheme.onSurface)
                        Text(server.baseUrl, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = {
                        val app = context.applicationContext as PorteroApp
                        scope.launch {
                            app.settings.remove(server.baseUrl)
                            onChanged()
                        }
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.settings_delete), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (servers.isEmpty()) {
                item { Text(stringResource(R.string.settings_none_yet), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Spacer(Modifier.height(8.dp))
        AppearanceRow(appearance, onAppearance)
        SetupRow(onOpen = onSetup)
        QuietNotificationRow(onOpen = {
            context.startActivity(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, CallService.CHANNEL_SERVICE),
            )
        })
        UpdateRow(
            state = updateState,
            onCheck = onCheckUpdates,
            onShowUpdate = onShowUpdate,
        )
    }
}

@Composable
private fun ServerEditor(
    initial: Server,
    onCancel: () -> Unit,
    onSaved: () -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var url by remember { mutableStateOf(initial.baseUrl) }
    var token by remember { mutableStateOf(initial.token) }
    var adminToken by remember { mutableStateOf(initial.adminToken) }
    // Held as data, not as a finished sentence: resolving the text here would
    // not survive a configuration change, and lint rightly rejects it.
    var probeCount by remember { mutableStateOf<Int?>(null) }
    var probeError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text(stringResource(R.string.settings_server), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.settings_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(stringResource(R.string.settings_url)) },
            placeholder = { Text("https://portero.example.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        TokenField(
            value = token,
            onValueChange = { token = it },
            label = stringResource(R.string.settings_token),
        )
        Spacer(Modifier.height(10.dp))
        TokenField(
            value = adminToken,
            onValueChange = { adminToken = it },
            label = stringResource(R.string.settings_admin_token),
            help = stringResource(R.string.settings_admin_token_help),
        )
        if (initial.configured) {
            val chooserTitle = stringResource(R.string.share_server)
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = {
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, ShareLink.build(initial))
                context.startActivity(Intent.createChooser(send, chooserTitle))
            }) { Text(stringResource(R.string.share_server)) }
            Text(stringResource(R.string.share_server_help), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                probeCount = null
                probeError = null
                scope.launch {
                    val app = context.applicationContext as PorteroApp
                    // copy() keeps what this form does not edit, such as the plate.
                    val server = initial.copy(name = name.trim(), baseUrl = url.trim(), token = token.trim(), adminToken = adminToken.trim())
                    // The outcome drives the save, not the text: matching on
                    // "Conectado" broke the moment the wording changed.
                    val probe = runCatching {
                        withContext(Dispatchers.IO) { app.api.devices(server) }
                    }
                    probe.fold(
                        onSuccess = { probeCount = it.size },
                        onFailure = { probeError = it.message ?: "" },
                    )
                    if (probe.isSuccess) {
                        app.settings.upsert(server)
                        onSaved()
                    }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (busy) R.string.settings_checking else R.string.settings_save))
        }
        probeCount?.let {
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.settings_connected, it),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        probeError?.let {
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.settings_error, it),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_cancel))
        }
    }
}

/** A token opens the door, so it stays hidden until somebody asks to see it. */
@Composable
private fun TokenField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    help: String? = null,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = help?.let { text -> { Text(text) } },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = stringResource(
                        if (visible) R.string.settings_token_hide else R.string.settings_token_show,
                    ),
                )
            }
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * "Check for updates": asks GitHub when nothing is known, and reopens the announcement when a
 * newer release was already found.
 */
/** Opens the checklist of everything the phone needs to ring. */
@Composable
private fun SetupRow(onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.padding(horizontal = 6.dp))
        Text(
            stringResource(R.string.setup_open),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun UpdateRow(state: UpdateUiState, onCheck: () -> Unit, onShowUpdate: () -> Unit) {
    val release = state.update?.latest
    val subtitle = when {
        state.checking -> stringResource(R.string.update_checking)
        state.ready != null -> stringResource(R.string.update_ready, state.ready)
        release != null -> stringResource(R.string.update_available_row, release.version)
        else -> null
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !state.checking) {
                if (release != null) onShowUpdate() else onCheck()
            }
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Icon(
            Icons.Filled.FileDownload,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.padding(horizontal = 6.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.update_check),
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun AppearanceRow(current: Appearance, onPick: (Appearance) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            stringResource(R.string.appearance_title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelLarge,
        )
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val options = listOf(
                Appearance.SYSTEM to R.string.appearance_system,
                Appearance.LIGHT to R.string.appearance_light,
                Appearance.DARK to R.string.appearance_dark,
            )
            options.forEachIndexed { i, (value, label) ->
                SegmentedButton(
                    selected = current == value,
                    onClick = { onPick(value) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(stringResource(label)) }
            }
        }
    }
}

/** Opens the system setting of the quiet listening channel, to hide it entirely. */
@Composable
private fun QuietNotificationRow(onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Icon(Icons.Filled.NotificationsOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.padding(horizontal = 6.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.quiet_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.quiet_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
