package app.portero.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.portero.R
import app.portero.data.AccessExpiry
import app.portero.data.AccessFormat
import app.portero.data.AccessToken
import app.portero.data.AccessTokens
import app.portero.data.ExpiryState
import app.portero.data.LastUse
import app.portero.data.PorteroApi
import app.portero.data.SCOPE_FULL
import app.portero.data.SCOPE_OPEN
import app.portero.data.Server
import app.portero.data.ShareLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

private sealed interface AccessUi {
    data object Loading : AccessUi
    data class Loaded(val list: AccessTokens, val at: Instant) : AccessUi
    data class Error(val message: String) : AccessUi
}

private sealed interface AccessDialog {
    data object New : AccessDialog
    data class Edit(val token: AccessToken) : AccessDialog
    data class Revoke(val token: AccessToken) : AccessDialog
    data class Created(val name: String, val link: String) : AccessDialog
}

/**
 * Who may use the door from the app: the backend tokens, the ones written in
 * its configuration and the ones made here, each limited or not, with an
 * expiry and a way to take it back. Needs the admin token.
 */
@Composable
fun AccessScreen(
    api: PorteroApi,
    server: Server,
    onBack: () -> Unit,
    startNew: Boolean = false,
    doorName: String = server.name,
) {
    var reload by remember { mutableIntStateOf(0) }
    var dialog by remember { mutableStateOf<AccessDialog?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var askedNew by remember { mutableStateOf(!startNew) }
    val scope = rememberCoroutineScope()

    val state by produceState<AccessUi>(AccessUi.Loading, server, reload) {
        value = runCatching {
            withContext(Dispatchers.IO) { AccessUi.Loaded(api.accessTokens(server), Instant.now()) }
        }.getOrElse { AccessUi.Error(it.message ?: "") }
    }

    // Arriving from "Crear un acceso para compartir" lands in the form, once.
    LaunchedEffect(state) {
        val ui = state
        if (!askedNew && ui is AccessUi.Loaded) {
            askedNew = true
            if (ui.list.store) dialog = AccessDialog.New
        }
    }

    /** Runs one change on the server, then reloads; [work] answers the dialog to show after. */
    fun change(work: () -> AccessDialog?) {
        busy = true
        message = null
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { work() } }
            result.onFailure { message = it.message ?: "" }
            busy = false
            dialog = result.getOrNull()
            reload += 1
        }
    }

    val store = (state as? AccessUi.Loaded)?.list?.store == true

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
                    stringResource(R.string.access_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (server.name.isNotBlank()) {
                    Text(server.name, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (store) {
                IconButton(onClick = { dialog = AccessDialog.New }, enabled = !busy) {
                    Icon(Icons.Filled.Add, stringResource(R.string.access_new), tint = MaterialTheme.colorScheme.onBackground)
                }
            }
            IconButton(onClick = { reload += 1 }) {
                Icon(Icons.Filled.Refresh, stringResource(R.string.action_refresh), tint = MaterialTheme.colorScheme.onBackground)
            }
        }

        message?.let {
            Text(stringResource(R.string.access_failed, it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
        }

        when (val ui = state) {
            AccessUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            is AccessUi.Error -> Text(
                stringResource(R.string.access_error, ui.message),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(16.dp),
            )

            is AccessUi.Loaded -> {
                val tokens = AccessFormat.sorted(ui.list.tokens)
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    if (!ui.list.store) {
                        item {
                            Text(
                                stringResource(R.string.access_no_store),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(16.dp))
                                    .padding(16.dp),
                            )
                        }
                    } else if (tokens.none { !it.fixed }) {
                        item { Text(stringResource(R.string.access_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    items(tokens, key = { it.id }) { token ->
                        AccessRow(
                            token = token,
                            now = ui.at,
                            enabled = !busy,
                            onEdit = { dialog = AccessDialog.Edit(token) },
                            onRevoke = { dialog = AccessDialog.Revoke(token) },
                        )
                    }
                }
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        AccessDialog.New -> AccessForm(
            title = stringResource(R.string.access_new),
            confirm = stringResource(R.string.access_create),
            initialName = "",
            initialScope = SCOPE_OPEN,
            editing = false,
            busy = busy,
            onDismiss = { dialog = null },
            onSave = { name, scopeValue, expiry ->
                change {
                    val created = api.createAccess(server, name, scopeValue, expiry?.expiresAt(Instant.now()))
                    AccessDialog.Created(created.name, ShareLink.build(server.copy(name = server.name.ifBlank { doorName }, token = created.token)))
                }
            },
        )
        is AccessDialog.Edit -> AccessForm(
            title = stringResource(R.string.access_edit),
            confirm = stringResource(R.string.action_save),
            initialName = d.token.name,
            initialScope = d.token.scope,
            editing = true,
            busy = busy,
            onDismiss = { dialog = null },
            onSave = { name, scopeValue, expiry ->
                change {
                    api.updateAccess(
                        server,
                        d.token.id,
                        name = name.takeIf { it != d.token.name },
                        scope = scopeValue.takeIf { it != d.token.scope },
                        expiry = expiry?.let { it.expiresAt(Instant.now()) ?: "" },
                    )
                    null
                }
            },
        )
        is AccessDialog.Revoke -> AlertDialog(
            onDismissRequest = { dialog = null },
            text = { Text(stringResource(R.string.access_confirm_revoke, d.token.name)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { change { api.revokeAccess(server, d.token.id); null } }) {
                    Text(stringResource(R.string.access_revoke), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
        is AccessDialog.Created -> CreatedDialog(d.name, d.link, onDone = { dialog = null })
    }
}

@Composable
private fun AccessRow(
    token: AccessToken,
    now: Instant,
    enabled: Boolean,
    onEdit: () -> Unit,
    onRevoke: () -> Unit,
) {
    val kind = when {
        token.admin -> stringResource(R.string.access_admin)
        token.limited -> stringResource(R.string.access_open)
        else -> stringResource(R.string.access_full)
    }
    val expiry = when (val e = AccessFormat.expiry(token, now)) {
        ExpiryState.Never -> null
        ExpiryState.Expired -> stringResource(R.string.access_expired)
        is ExpiryState.Until -> stringResource(R.string.access_expires_on, e.day)
    }
    val expired = AccessFormat.expiry(token, now) == ExpiryState.Expired
    val hint = listOfNotNull(
        kind,
        if (token.fixed) stringResource(R.string.access_fixed) else null,
        expiry,
        lastUseLabel(AccessFormat.lastUse(token, now)),
        token.lastIp.ifBlank { null },
    ).joinToString(" · ")
    SectionCard {
        OptionRow(
            icon = null,
            title = token.name.ifBlank { token.id },
            hint = hint,
            onClick = null,
            titleColor = if (expired) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            leading = {
                Box(
                    Modifier.size(40.dp).background(
                        if (token.limited) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
                        CircleShape,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (token.limited) Icons.Filled.LockOpen else Icons.Filled.Key,
                        contentDescription = null,
                        tint = if (token.limited) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            trailing = {
                if (!token.fixed) {
                    Row {
                        IconButton(onClick = onEdit, enabled = enabled) {
                            Icon(Icons.Filled.Edit, stringResource(R.string.access_edit), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = onRevoke, enabled = enabled) {
                            Icon(Icons.Filled.Delete, stringResource(R.string.access_revoke), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun lastUseLabel(use: LastUse): String = when (use) {
    LastUse.Never -> stringResource(R.string.access_never_used)
    LastUse.JustNow -> stringResource(R.string.access_used_now)
    is LastUse.Minutes -> stringResource(R.string.access_used_minutes, use.n.toInt())
    is LastUse.Hours -> stringResource(R.string.access_used_hours, use.n.toInt())
    is LastUse.Days -> pluralStringResource(R.plurals.access_used_days, use.n.toInt(), use.n.toInt())
    is LastUse.On -> stringResource(R.string.access_used_on, use.day)
}

/** Name, kind and expiry of an access. Editing adds "Sin cambios" for the expiry, chosen by default. */
@Composable
private fun AccessForm(
    title: String,
    confirm: String,
    initialName: String,
    initialScope: String,
    editing: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, scope: String, expiry: AccessExpiry?) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var scopeValue by remember { mutableStateOf(initialScope) }
    // Null is "Sin cambios" when editing; a new access starts without expiry.
    var expiry by remember { mutableStateOf(if (editing) null else AccessExpiry.NEVER) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(AccessFormat.NAME_MAX) },
                    label = { Text(stringResource(R.string.access_name)) },
                    supportingText = { Text(stringResource(R.string.access_name_help)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.access_type), style = MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    Choice(stringResource(R.string.access_full), stringResource(R.string.access_full_help), scopeValue == SCOPE_FULL) { scopeValue = SCOPE_FULL }
                    Choice(stringResource(R.string.access_open), stringResource(R.string.access_open_help), scopeValue == SCOPE_OPEN) { scopeValue = SCOPE_OPEN }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.access_expiry), style = MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    if (editing) Choice(stringResource(R.string.access_expiry_keep), null, expiry == null) { expiry = null }
                    Choice(stringResource(R.string.access_expiry_never), null, expiry == AccessExpiry.NEVER) { expiry = AccessExpiry.NEVER }
                    Choice(stringResource(R.string.access_expiry_day), null, expiry == AccessExpiry.DAY) { expiry = AccessExpiry.DAY }
                    Choice(stringResource(R.string.access_expiry_week), null, expiry == AccessExpiry.WEEK) { expiry = AccessExpiry.WEEK }
                    Choice(stringResource(R.string.access_expiry_month), null, expiry == AccessExpiry.MONTH) { expiry = AccessExpiry.MONTH }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && AccessFormat.validName(name),
                onClick = { onSave(name.trim(), scopeValue, expiry) },
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun Choice(label: String, help: String?, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (help != null) {
                Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The link with the new secret, shown the one time the server hands it out. */
@Composable
private fun CreatedDialog(name: String, link: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.access_share)
    val copied = stringResource(R.string.access_copied)
    AlertDialog(
        // A tap outside would lose the only copy of the token.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.access_created_title)) },
        text = {
            Column {
                Text(stringResource(R.string.access_created_text, name))
                Spacer(Modifier.height(12.dp))
                SelectionContainer {
                    Text(
                        link,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.access_created_once), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                        context.startActivity(Intent.createChooser(send, chooserTitle))
                    }) { Text(stringResource(R.string.access_share)) }
                    TextButton(onClick = {
                        copyLink(context, link)
                        Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
                    }) { Text(stringResource(R.string.access_copy)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.access_done)) } },
    )
}

/** Marked sensitive, so the keyboard and the clipboard preview do not show the token. */
private fun copyLink(context: Context, link: String) {
    val clip = ClipData.newPlainText("portero", link)
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}
