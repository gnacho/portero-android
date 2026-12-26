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
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import app.portero.data.SetupStatus
import android.net.Uri
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Switch
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.portero.BuildConfig
import app.portero.ui.theme.Accent
import app.portero.ui.theme.accented
import app.portero.ui.theme.baseScheme

@Composable
fun SettingsScreen(
    servers: List<Server>,
    onBack: (() -> Unit)?,
    onChanged: () -> Unit,
    updateState: UpdateUiState,
    onCheckUpdates: () -> Unit,
    onShowUpdate: () -> Unit,
    onSetup: () -> Unit,
    setupStatus: SetupStatus? = null,
    appearance: Appearance = Appearance.SYSTEM,
    onAppearance: (Appearance) -> Unit = {},
    accent: Accent = Accent.SLATE,
    onAccent: (Accent) -> Unit = {},
    updateOnStart: Boolean = true,
    onUpdateOnStart: (Boolean) -> Unit = {},
    addNew: Boolean = false,
    onAddConsumed: () -> Unit = {},
    edit: Server? = null,
    onEditConsumed: () -> Unit = {},
    onSubScreen: (Boolean) -> Unit = {},
    onCreateAccess: (Server) -> Unit = {},
) {
    var editing by remember { mutableStateOf<Server?>(null) }
    // The door form is a sub-screen: the tab bar hides, as on the door screen.
    val inForm = editing != null
    LaunchedEffect(inForm) { onSubScreen(inForm) }
    DisposableEffect(Unit) { onDispose { onSubScreen(false) } }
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

    editing?.let { door ->
        val index = servers.indexOfFirst { it.normalizedBase() == door.normalizedBase() }
        BackHandler { editing = null }
        DoorSettingsScreen(
            initial = door,
            index = if (index >= 0) index else servers.size,
            isNew = index < 0 || !door.configured,
            takenColors = servers.mapIndexedNotNull { i, it -> if (i == index) null else DoorBadge.of(it, i).colorIndex }.toSet(),
            onCancel = { editing = null },
            onSaved = {
                editing = null
                onChanged()
            },
            onCreateAccess = { onCreateAccess(door) },
        )
        return
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onBackground)
                    }
                }
                Text(
                    stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = if (onBack == null) 4.dp else 0.dp, top = 8.dp, bottom = 4.dp),
                )
            }
        }
        item { SetupBlock(setupStatus, onSetup) }

        item { SectionTitle(stringResource(R.string.settings_my_doors)) }
        item {
            SectionCard {
                servers.forEachIndexed { index, server ->
                    OptionRow(
                        icon = null,
                        title = server.name.ifBlank { server.baseUrl },
                        hint = listOfNotNull(
                            server.baseUrl.substringAfter("://").trimEnd('/'),
                            stringResource(R.string.settings_ring_here_off_short).takeIf { !server.ring },
                        ).joinToString(" · "),
                        onClick = { editing = server },
                        leading = { BadgePlate(DoorBadge.of(server, index)) },
                    )
                    SectionDivider()
                }
                OptionRow(
                    icon = Icons.Filled.Add,
                    title = stringResource(R.string.settings_add_door),
                    hint = stringResource(R.string.settings_add_door_hint),
                    onClick = { editing = Server() },
                    titleColor = MaterialTheme.colorScheme.primary,
                    trailing = {},
                )
            }
        }

        item { SectionTitle(stringResource(R.string.appearance_title)) }
        item {
            SectionCard {
                AppearanceRow(appearance, onAppearance)
                SectionDivider()
                AccentRow(accent, onAccent)
            }
        }

        item { SectionTitle(stringResource(R.string.replies_section)) }
        item { QuickRepliesCard() }

        item { SectionTitle(stringResource(R.string.settings_general_section)) }
        item {
            SectionCard {
                OptionRow(
                    icon = Icons.Filled.NotificationsOff,
                    title = stringResource(R.string.quiet_title),
                    hint = stringResource(R.string.quiet_hint),
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .putExtra(Settings.EXTRA_CHANNEL_ID, CallService.CHANNEL_SERVICE),
                        )
                    },
                )
                SectionDivider()
                OptionRow(
                    icon = Icons.Filled.Autorenew,
                    title = stringResource(R.string.settings_update_on_start),
                    hint = stringResource(R.string.settings_update_on_start_hint),
                    onClick = { onUpdateOnStart(!updateOnStart) },
                    trailing = { Switch(checked = updateOnStart, onCheckedChange = onUpdateOnStart) },
                )
            }
        }

        item { SectionTitle(stringResource(R.string.settings_about_section)) }
        item {
            SectionCard {
                OptionRow(
                    icon = Icons.Filled.Info,
                    title = stringResource(R.string.settings_version),
                    hint = stringResource(R.string.settings_version_value, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    onClick = {},
                    trailing = {},
                )
                SectionDivider()
                UpdateRow(state = updateState, onCheck = onCheckUpdates, onShowUpdate = onShowUpdate)
                SectionDivider()
                LinkRow(Icons.Filled.Code, R.string.settings_source, R.string.settings_source_hint, "$REPO_URL")
                SectionDivider()
                LinkRow(Icons.Filled.BugReport, R.string.settings_report_bug, R.string.settings_report_bug_hint, "$REPO_URL/issues/new")
                SectionDivider()
                LinkRow(Icons.Filled.Gavel, R.string.settings_licence, R.string.settings_licence_hint, "$REPO_URL/blob/main/LICENSE")
            }
        }
    }
}

/**
 * "Este móvil podría no sonar" with what is missing and a button to fix it, or
 * a quiet row to check again when everything is in place.
 */
@Composable
private fun SetupBlock(status: SetupStatus?, onSetup: () -> Unit) {
    if (status != null && !status.ready) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.settings_may_not_ring), color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.SemiBold)
                    Text(
                        pluralStringResource(R.plurals.settings_missing, status.blocking.size, status.blocking.size),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(onClick = onSetup) { Text(stringResource(R.string.settings_fix)) }
            }
        }
    } else {
        Spacer(Modifier.height(12.dp))
        SectionCard {
            OptionRow(
                icon = Icons.Filled.NotificationsActive,
                title = stringResource(R.string.setup_open),
                hint = if (status != null) stringResource(R.string.settings_ready_to_ring) else null,
                onClick = onSetup,
            )
        }
    }
}

/** A token opens the door, so it stays hidden until somebody asks to see it. */
@Composable
internal fun TokenField(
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Icon(
            Icons.Filled.FileDownload,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.update_check),
                color = MaterialTheme.colorScheme.onSurface,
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

private const val REPO_URL = "https://github.com/gnacho/portero-android"

/** A row that opens a web page; quiet if no browser is there to take it. */
@Composable
private fun LinkRow(icon: ImageVector, title: Int, hint: Int, url: String) {
    val context = LocalContext.current
    OptionRow(
        icon = icon,
        title = stringResource(title),
        hint = stringResource(hint),
        onClick = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        },
        trailing = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}

/** Colour dots for the accent; the wallpaper one only from Android 12. */
@Composable
private fun AccentRow(current: Accent, onPick: (Accent) -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val options = Accent.entries.filter { it != Accent.SYSTEM || Accent.systemAvailable }
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(stringResource(R.string.accent_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(accentLabel(current)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            options.forEach { option ->
                val color = accented(baseScheme(dark), option, dark).primary
                val selected = option == current
                val label = stringResource(accentLabel(option))
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .border(
                            width = if (selected) 3.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                            shape = CircleShape,
                        )
                        .padding(if (selected) 5.dp else 2.dp)
                        .clip(CircleShape)
                        .background(color)
                        .semantics {
                            contentDescription = label
                            this.selected = selected
                            role = Role.RadioButton
                        }
                        .clickable { onPick(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (option == Accent.SYSTEM) {
                        Icon(Icons.Filled.Wallpaper, contentDescription = null, tint = accented(baseScheme(dark), option, dark).onPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

private fun accentLabel(accent: Accent): Int = when (accent) {
    Accent.SLATE -> R.string.accent_slate
    Accent.SYSTEM -> R.string.accent_system
    Accent.BLUE -> R.string.accent_blue
    Accent.GREEN -> R.string.accent_green
    Accent.ORANGE -> R.string.accent_orange
    Accent.PURPLE -> R.string.accent_purple
}

@Composable
private fun AppearanceRow(current: Appearance, onPick: (Appearance) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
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

