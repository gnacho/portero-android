package app.portero.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.portero.R
import app.portero.data.CallAction
import app.portero.data.CallEvent
import app.portero.data.Capabilities
import app.portero.data.DoorCapabilities
import app.portero.data.HttpStatusException
import app.portero.data.Device
import app.portero.data.DoorBadge
import app.portero.data.PorteroApi
import app.portero.data.Server
import app.portero.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

data class DeviceCard(val server: Server, val device: Device)

/** One door on the home screen: a configured server, its plate and devices. */
data class Door(
    val server: Server,
    val badge: DoorBadge,
    val doorbell: DeviceCard?,
    val cameras: List<DeviceCard>,
) {
    val key: String get() = server.normalizedBase()
    val title: String get() = server.name.ifBlank { doorbell?.device?.name ?: server.baseUrl }

    companion object {
        /** Doors follow the saved order, which is also what numbers their plates. */
        fun group(servers: List<Server>, cards: List<DeviceCard>): List<Door> =
            servers.mapIndexedNotNull { index, server ->
                if (!server.configured) return@mapIndexedNotNull null
                val mine = cards.filter { it.server.normalizedBase() == server.normalizedBase() }
                Door(
                    server = server,
                    badge = DoorBadge.of(server, index),
                    doorbell = mine.firstOrNull { it.device.doorbell },
                    cameras = mine.filterNot { it.device.doorbell },
                )
            }
    }
}

@Composable
fun HomeScreen(
    api: PorteroApi,
    doors: List<Door>,
    loading: Boolean,
    error: String?,
    cacheDir: File,
    onOpen: (DeviceCard) -> Unit,
    onPeople: (Server) -> Unit,
    onAddDoor: () -> Unit,
    onTalk: (DeviceCard) -> Unit = onOpen,
    onRefresh: () -> Unit,
    setupWarning: Boolean = false,
    onSetup: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.doors_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onAddDoor) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.doors_add), tint = MaterialTheme.colorScheme.onBackground)
                }
            }

            // Something the phone needs to ring is missing: say so where it is seen.
            if (setupWarning) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.tertiaryContainer)
                        .clickable(onClick = onSetup)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.setup_home_warning),
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (error != null) {
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            if (loading && doors.all { it.doorbell == null && it.cameras.isEmpty() }) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                PullToRefreshBox(isRefreshing = loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        items(doors, key = { it.key }) { door ->
                            DoorTile(door, api, cacheDir, snackbar, onOpen, onPeople, onTalk)
                        }
                        val cameras = doors.flatMap { door -> door.cameras.map { door to it } }
                        if (cameras.isNotEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.doors_cameras),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                                )
                            }
                            items(cameras, key = { it.first.key + "/" + it.second.device.id }) { (door, card) ->
                                CameraRow(door, card, onClick = { onOpen(card) })
                            }
                        }
                        if (doors.isEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.home_empty),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

/** The coloured plate with the door's short label. */
@Composable
fun BadgePlate(badge: DoorBadge, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(badge.argb)),
        contentAlignment = Alignment.Center,
    ) {
        Text(badge.label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
    }
}

data class Snapshot(val bitmap: Bitmap, val takenAt: Long)

@Composable
private fun DoorTile(
    door: Door,
    api: PorteroApi,
    cacheDir: File,
    snackbar: SnackbarHostState,
    onOpen: (DeviceCard) -> Unit,
    onPeople: (Server) -> Unit,
    onTalk: (DeviceCard) -> Unit,
) {
    val resources = LocalResources.current
    val known by Capabilities.state.collectAsStateWithLifecycle()
    val caps = remember(known, door.server) { Capabilities.of(door.server) }
    val scope = rememberCoroutineScope()
    var opening by remember { mutableStateOf(false) }
    var stateReload by remember { mutableIntStateOf(0) }
    val doorColor = Color(door.badge.argb)

    val state by produceState<CallEvent?>(null, door.key, stateReload) {
        value = withContext(Dispatchers.IO) { runCatching { api.state(door.server) }.getOrNull() }
    }
    val snapshot by produceState<Snapshot?>(null, door.key, door.doorbell?.device?.id) {
        val device = door.doorbell?.device ?: return@produceState
        value = withContext(Dispatchers.IO) { loadSnapshot(api, door.server, device, cacheDir) }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
                // The picture is the door: tapping it is how you talk to it. A
                // token that may only open has no call to go to, only the door.
                .clickable(enabled = door.doorbell != null) { door.doorbell?.let(if (caps.limited) onOpen else onTalk) },
            contentAlignment = Alignment.Center,
        ) {
            val shot = snapshot
            if (shot != null) {
                Image(
                    bitmap = shot.bitmap.asImageBitmap(),
                    contentDescription = door.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Text(
                    stringResource(R.string.door_image_at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(shot.takenAt))),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x99000000))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            } else {
                Text(stringResource(R.string.camera_no_image), color = Color(0xFFA9B5C9), style = MaterialTheme.typography.bodySmall)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = door.doorbell != null) { door.doorbell?.let(onOpen) }
                .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BadgePlate(door.badge)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    door.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val (label, tone) = doorState(state)
                Text(label, color = tone, style = MaterialTheme.typography.bodySmall)
            }
            if (caps.limited) {
                OpenOnlyBadge(Modifier.padding(end = 6.dp))
            }
            if (door.server.admin) {
                IconButton(onClick = { onPeople(door.server) }) {
                    Icon(Icons.Filled.ManageAccounts, stringResource(R.string.people_title), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (door.doorbell != null && caps.has(DoorCapabilities.OPEN)) {
                OpenButton(color = doorColor, busy = opening) {
                    opening = true
                    scope.launch {
                        val result = runCatching { withContext(Dispatchers.IO) { api.action(door.server, CallAction.OPEN) } }
                        opening = false
                        stateReload += 1
                        val asleep = caps.sleeps && (result.exceptionOrNull() as? HttpStatusException)?.code == 409
                        if (asleep) {
                            // A sleeping Wi-Box: offer to leave the open requested.
                            val answer = snackbar.showSnackbar(
                                resources.getString(R.string.door_is_asleep, door.title),
                                actionLabel = resources.getString(R.string.door_open_when_awake),
                                withDismissAction = true,
                                duration = SnackbarDuration.Long,
                            )
                            if (answer == SnackbarResult.ActionPerformed) {
                                val later = runCatching { withContext(Dispatchers.IO) { api.action(door.server, CallAction.OPEN_WHEN_AWAKE) } }
                                stateReload += 1
                                snackbar.showSnackbar(
                                    later.fold(
                                        onSuccess = { resources.getString(R.string.door_will_open) },
                                        onFailure = { resources.getString(R.string.door_open_failed, it.message?.lineSequence()?.firstOrNull().orEmpty()) },
                                    ),
                                )
                            }
                            return@launch
                        }
                        snackbar.showSnackbar(
                            result.fold(
                                onSuccess = { resources.getString(R.string.door_opened, door.title) },
                                onFailure = { resources.getString(R.string.door_open_failed, it.message?.lineSequence()?.firstOrNull().orEmpty()) },
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** How long the armed "¿Abrir?" waits for the second tap before it gives up. */
private const val OPEN_ARMED_MS = 4_000L

/**
 * Opening takes two taps: the first arms the button ("¿Abrir?"), the second
 * opens. One stray tap on the home screen never opens a door.
 */
@Composable
private fun OpenButton(color: Color, busy: Boolean, onOpen: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(OPEN_ARMED_MS)
            armed = false
        }
    }
    val label = when {
        busy -> R.string.door_opening
        armed -> R.string.door_open_confirm
        else -> R.string.door_open_button
    }
    Button(
        onClick = {
            if (armed) {
                armed = false
                onOpen()
            } else {
                armed = true
            }
        },
        enabled = !busy,
        shape = RoundedCornerShape(14.dp),
        colors = if (armed) {
            ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
        } else {
            ButtonDefaults.outlinedButtonColors(contentColor = color)
        },
        border = if (armed) null else BorderStroke(1.5.dp, color),
        modifier = Modifier.height(44.dp),
    ) {
        Icon(Icons.Filled.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(label), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun doorState(state: CallEvent?): Pair<String, Color> {
    val door = state?.door
    val wibox = state?.wibox
    return when {
        state == null -> stringResource(R.string.door_unknown) to MaterialTheme.colorScheme.onSurfaceVariant
        !state.online -> stringResource(R.string.door_offline) to MaterialTheme.colorScheme.error
        wibox?.opening == true -> stringResource(R.string.door_opening_when_awake) to Tone.open
        wibox != null && wibox.awake -> stringResource(R.string.door_awake) to Tone.ok
        wibox != null -> stringResource(R.string.door_asleep) to MaterialTheme.colorScheme.onSurfaceVariant
        door?.alwaysOpen == true -> stringResource(R.string.door_always_open) to Tone.open
        door?.isOpen == true -> stringResource(R.string.door_is_open) to Tone.open
        else -> stringResource(R.string.door_closed) to Tone.ok
    }
}

@Composable
private fun CameraRow(door: Door, card: DeviceCard, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgePlate(door.badge)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(card.device.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
            Text(door.title, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.Filled.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Fresh snapshot when the backend answers, otherwise the last cached one with its time. */
internal fun loadSnapshot(api: PorteroApi, server: Server, device: Device, cacheDir: File): Snapshot? {
    val cached = File(cacheDir, "snap-${server.normalizedBase().hashCode()}-${device.id}.jpg")
    val fresh = runCatching { api.snapshotTaken(server, device.id) }.getOrNull()
    val (bytes, at) = when {
        fresh != null -> {
            val taken = fresh.second ?: System.currentTimeMillis()
            runCatching {
                cached.writeBytes(fresh.first)
                cached.setLastModified(taken)
            }
            fresh.first to taken
        }
        cached.exists() -> cached.readBytes() to cached.lastModified()
        else -> return null
    }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    return Snapshot(bitmap, at)
}
