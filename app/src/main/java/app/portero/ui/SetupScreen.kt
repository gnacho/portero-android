package app.portero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.portero.R
import app.portero.data.SetupItem
import app.portero.data.SetupStatus

private val Ok = Color(0xFF5BC68A)
private val Missing = Color(0xFFE0A84F)
private val Muted = Color(0xFF93A1B3)

/**
 * "Make sure the doorbell rings": every setting the phone needs, its live
 * state and a button to the page that changes it. Apps cannot flip these
 * themselves, so each row explains why and opens the right screen.
 */
@Composable
fun SetupScreen(
    status: SetupStatus,
    onFix: (SetupItem) -> Unit,
    onVendorConfirmed: (Boolean) -> Unit,
    onDone: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDone) {
                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = Color.White)
            }
            Text(
                stringResource(R.string.setup_title),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (status.ready) R.string.setup_ready else R.string.setup_intro),
            color = if (status.ready) Ok else Muted,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(status.items, key = { it.first.name }) { (item, ok) ->
                SetupRow(item, ok, onFix = { onFix(item) }, onVendorConfirmed = onVendorConfirmed)
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (status.ready) R.string.setup_done else R.string.setup_later))
        }
    }
}

@Composable
private fun SetupRow(item: SetupItem, ok: Boolean, onFix: () -> Unit, onVendorConfirmed: (Boolean) -> Unit) {
    val optional = item == SetupItem.MICROPHONE
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF141A22)).padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            when {
                ok -> Icons.Filled.CheckCircle
                optional -> Icons.Filled.Info
                else -> Icons.Filled.Warning
            },
            contentDescription = stringResource(if (ok) R.string.setup_state_ok else R.string.setup_state_missing),
            tint = when {
                ok -> Ok
                optional -> Muted
                else -> Missing
            },
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(titleOf(item)), color = Color.White, style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(hintOf(item)), color = Muted, style = MaterialTheme.typography.bodySmall)
            if (!ok || item == SetupItem.VENDOR_AUTOSTART) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onFix) { Text(stringResource(R.string.setup_fix)) }
                    // The vendor switch cannot be read back, so the user says so.
                    if (item == SetupItem.VENDOR_AUTOSTART) {
                        TextButton(onClick = { onVendorConfirmed(!ok) }) {
                            Text(stringResource(if (ok) R.string.setup_vendor_undo else R.string.setup_vendor_done))
                        }
                    }
                }
            }
        }
    }
}

private fun titleOf(item: SetupItem): Int = when (item) {
    SetupItem.NOTIFICATIONS -> R.string.setup_notifications
    SetupItem.FULL_SCREEN -> R.string.setup_full_screen
    SetupItem.BATTERY -> R.string.setup_battery
    SetupItem.VENDOR_AUTOSTART -> R.string.background_title
    SetupItem.MICROPHONE -> R.string.setup_microphone
}

private fun hintOf(item: SetupItem): Int = when (item) {
    SetupItem.NOTIFICATIONS -> R.string.setup_notifications_hint
    SetupItem.FULL_SCREEN -> R.string.setup_full_screen_hint
    SetupItem.BATTERY -> R.string.setup_battery_hint
    SetupItem.VENDOR_AUTOSTART -> R.string.background_hint
    SetupItem.MICROPHONE -> R.string.setup_microphone_hint
}
