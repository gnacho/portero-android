package app.portero.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.portero.R
import app.portero.data.AccessEvent
import app.portero.data.CallAction
import app.portero.data.CallEvent
import app.portero.data.PorteroApi
import app.portero.service.CallService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** How often the open door screen refreshes the door state. */
private const val STATE_POLL_MS = 3_000L

/**
 * One door: live picture with its cameras, state, swipe to open, talk, keep it
 * open, people, a test ring and the latest events.
 */
@Composable
fun DoorScreen(
    api: PorteroApi,
    door: Door,
    cacheDir: File,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onTalk: (DeviceCard) -> Unit,
    onPeople: () -> Unit,
    onActivity: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val doorColor = Color(door.badge.argb)
    val devices = listOfNotNull(door.doorbell) + door.cameras
    var selected by remember(door.key) { mutableStateOf(devices.firstOrNull()) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    val state by produceState<CallEvent?>(null, door.key, reload) {
        while (true) {
            withContext(Dispatchers.IO) { runCatching { api.state(door.server) }.getOrNull() }?.let { value = it }
            delay(STATE_POLL_MS)
        }
    }
    val latest by produceState<List<AccessEvent>?>(null, door.key) {
        value = withContext(Dispatchers.IO) { runCatching { api.history(door.server, limit = 3).events }.getOrNull() }
    }

    fun act(action: CallAction, done: String) {
        busy = true
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { api.action(door.server, action) } }
            busy = false
            reload += 1
            snackbar.showSnackbar(
                result.fold(
                    onSuccess = { done },
                    onFailure = { resources.getString(R.string.door_open_failed, it.message?.lineSequence()?.firstOrNull().orEmpty()) },
                ),
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onBackground)
                }
                BadgePlate(door.badge)
                Spacer(Modifier.width(12.dp))
                Text(
                    door.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onSettings) {
                    Icon(Icons.Filled.Tune, stringResource(R.string.door_settings), tint = MaterialTheme.colorScheme.onBackground)
                }
            }

            LivePicture(door, selected)

            if (devices.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    devices.forEach { card ->
                        CameraThumb(api, card, cacheDir, card == selected, Modifier.weight(1f)) { selected = card }
                    }
                }
            }

            Column(Modifier.padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(8.dp))
                val (label, tone) = doorState(state)
                Text(label, color = tone, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                SwipeToOpen(
                    label = stringResource(if (busy) R.string.door_opening else R.string.door_swipe),
                    color = doorColor,
                    busy = busy,
                    enabled = door.doorbell != null,
                    onOpen = { act(CallAction.OPEN, resources.getString(R.string.door_opened, door.title)) },
                )
                door.doorbell?.let { bell ->
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(
                        onClick = { onTalk(bell) },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.door_talk))
                    }
                }

                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    val status = state?.door
                    if (status != null) {
                        OptionRow(
                            icon = Icons.Filled.LockOpen,
                            title = stringResource(R.string.door_keep_open),
                            hint = stringResource(R.string.door_keep_open_hint),
                            onClick = null,
                        ) {
                            Switch(
                                checked = status.alwaysOpen,
                                enabled = !busy,
                                onCheckedChange = { on ->
                                    if (on) {
                                        act(CallAction.ALWAYS_OPEN, resources.getString(R.string.door_kept_open))
                                    } else {
                                        act(CallAction.RESUME, resources.getString(R.string.door_resumed))
                                    }
                                },
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (door.server.admin) {
                        OptionRow(Icons.Filled.People, stringResource(R.string.people_title), stringResource(R.string.door_people_hint), onPeople)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    OptionRow(
                        Icons.Filled.NotificationsActive,
                        stringResource(R.string.door_test_ring),
                        stringResource(R.string.door_test_ring_hint),
                        onClick = { CallService.test(context, door.server) },
                    )
                }

                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.door_latest),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onActivity) {
                        Text(stringResource(R.string.door_see_all), textDecoration = TextDecoration.Underline)
                    }
                }
                when (val events = latest) {
                    null -> Unit
                    else -> if (events.isEmpty()) {
                        Text(stringResource(R.string.history_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    } else {
                        events.forEach { event ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(event.title, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Medium)
                                    if (event.detail.isNotBlank()) {
                                        Text(event.detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Text(event.time, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

@Composable
private fun LivePicture(door: Door, card: DeviceCard?) {
    val stream = card?.device?.stream?.ifBlank { if (card.device.doorbell) DEFAULT_DOORBELL_STREAM else "" }.orEmpty()
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
        if (card != null && stream.isNotBlank()) {
            ZoomableBox(Modifier.fillMaxSize()) {
                PlayerSurface(url = door.server.hlsUrl(stream), token = door.server.token)
            }
            Text(
                stringResource(R.string.door_live),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        } else {
            Text(stringResource(R.string.camera_no_image), color = Color(0xFFA9B5C9), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CameraThumb(
    api: PorteroApi,
    card: DeviceCard,
    cacheDir: File,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shot by produceState<Snapshot?>(null, card.server.normalizedBase(), card.device.id) {
        value = withContext(Dispatchers.IO) { loadSnapshot(api, card.server, card.device, cacheDir) }
    }
    Column(modifier.clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black)
                .then(
                    if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, RoundedCornerShape(10.dp)) else Modifier,
                ),
        ) {
            shot?.let {
                Image(it.bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Text(
            card.device.name,
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun OptionRow(
    icon: ImageVector,
    title: String,
    hint: String,
    onClick: (() -> Unit)?,
    trailing: @Composable () -> Unit = {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    },
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        trailing()
    }
}
