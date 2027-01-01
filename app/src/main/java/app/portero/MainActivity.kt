package app.portero

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.portero.ui.BadgePlate
import app.portero.ui.Door
import app.portero.ui.DoorScreen
import app.portero.data.DoorBadge
import app.portero.ui.theme.Accent
import app.portero.ui.theme.Appearance
import app.portero.ui.theme.PorteroTheme
import app.portero.ui.theme.VideoScheme
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.portero.data.Device
import app.portero.data.Server
import app.portero.data.ShareLink
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import app.portero.data.SetupItem
import app.portero.data.SetupStatus
import app.portero.service.CallService
import app.portero.service.SetupChecks
import app.portero.ui.SetupScreen
import androidx.lifecycle.lifecycleScope
import app.portero.ui.CameraScreen
import app.portero.ui.DeviceCard
import app.portero.ui.DoorbellCall
import app.portero.ui.ActivityScreen
import app.portero.data.Capabilities
import app.portero.ui.PeopleScreen
import app.portero.ui.AccessScreen
import app.portero.ui.HomeScreen
import app.portero.ui.SettingsScreen
import app.portero.update.InstallPermissionDialog
import app.portero.update.UpdateDialog
import app.portero.update.UpdateMessage
import app.portero.update.UpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource

class MainActivity : ComponentActivity() {

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { refreshSetup() }

    /** Live state of the setup checklist, re-read whenever the app comes back. */
    private var setupStatus by mutableStateOf<SetupStatus?>(null)

    /**
     * Permissions already asked for in this session. Android stops showing the
     * runtime dialog after two refusals, so a second tap opens the settings page.
     */
    private val askedPermissions = mutableSetOf<String>()

    override fun onResume() {
        super.onResume()
        refreshSetup()
        updateViewModel.onAppResumed()
    }

    private fun refreshSetup() {
        val app = application as PorteroApp
        lifecycleScope.launch {
            val confirmed = app.settings.vendorAutostartConfirmed.first()
            setupStatus = SetupChecks.read(this@MainActivity, confirmed)
        }
    }

    private fun fixSetup(item: SetupItem) {
        val permission = SetupChecks.permissionFor(item)
        if (permission != null && askedPermissions.add(permission)) {
            permissions.launch(arrayOf(permission))
        } else {
            SetupChecks.openSettings(this, item)
        }
    }

    private val updateViewModel: UpdateViewModel by viewModels {
        val app = application as PorteroApp
        UpdateViewModel.factory(
            app.updateRepository,
            app.updateInstaller,
            BuildConfig.VERSION_NAME,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Permissions and system settings are asked for from the setup
        // checklist, one at a time and explained, not fired all at once here.

        sharedServer = ShareLink.parse(intent?.dataString)
        setContent {
            val app = application as PorteroApp
            val context = LocalContext.current
            val scope = rememberCoroutineScope()

            var servers by remember { mutableStateOf<List<Server>>(emptyList()) }
            var cards by remember { mutableStateOf<List<DeviceCard>>(emptyList()) }
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf<String?>(null) }
            var tab by rememberSaveable { mutableStateOf(Tab.DOORS) }
            var addDoor by remember { mutableStateOf(false) }
            var editDoor by remember { mutableStateOf<Server?>(null) }
            var doorKey by rememberSaveable { mutableStateOf<String?>(null) }
            var callCard by remember { mutableStateOf<DeviceCard?>(null) }
            var camera by remember { mutableStateOf<DeviceCard?>(null) }
            var doorForm by remember { mutableStateOf(false) }
            var activityServer by rememberSaveable { mutableStateOf<String?>(null) }
            var peopleServer by remember { mutableStateOf<Server?>(null) }
            var accessServer by remember { mutableStateOf<Server?>(null) }
            // Opened from the door settings: lands in the form, and goes back there.
            var accessFromSettings by remember { mutableStateOf(false) }
            var reload by remember { mutableStateOf(0) }
            var showSetup by remember { mutableStateOf(false) }
            val appearance by app.settings.appearance.collectAsStateWithLifecycle(initialValue = "system")
            val accent by app.settings.accent.collectAsStateWithLifecycle(initialValue = "slate")
            val updateOnStart by app.settings.updateCheckOnStart.collectAsStateWithLifecycle(initialValue = true)

            val updateState by updateViewModel.state.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                // Once after install, and once more when a release adds a step.
                if (app.settings.setupSeenRevision.first() < SetupChecks.REVISION) showSetup = true
            }

            LaunchedEffect(Unit) {
                servers = app.settings.servers.first()
                if (servers.any { it.configured }) CallService.start(context)
            }

            // Announce a newer release on start (at most once a day). The dialog itself only
            // shows over the resting home screen, never over a ringing or active call.
            LaunchedEffect(Unit) { if (app.settings.updateCheckOnStart.first()) updateViewModel.checkOnStart() }
            LaunchedEffect(updateState.message) {
                val message = updateState.message ?: return@LaunchedEffect
                val text = when (message) {
                    UpdateMessage.UpToDate -> getString(R.string.update_up_to_date)
                    is UpdateMessage.RateLimited -> getString(R.string.update_rate_limited)
                    UpdateMessage.CheckFailed -> getString(R.string.update_check_failed)
                    UpdateMessage.DownloadFailed -> getString(R.string.update_download_failed)
                }
                Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show()
                updateViewModel.messageShown()
            }

            LaunchedEffect(servers) {
                withContext(Dispatchers.IO) { Capabilities.refresh(app.api, servers) }
            }

            LaunchedEffect(servers, reload) {
                loading = true
                error = null
                cards = withContext(Dispatchers.IO) {
                    servers.filter { it.configured }.flatMap { server ->
                        runCatching { app.api.devices(server).map { DeviceCard(server, it) } }
                            .onFailure { error = "${server.name.ifBlank { server.baseUrl }}: ${it.message?.lineSequence()?.first()}" }
                            .getOrDefault(emptyList())
                    }
                }
                loading = false
            }

            val doors = remember(servers, cards) { Door.group(servers, cards) }
            val openDoor = doors.firstOrNull { it.key == doorKey }
            // A call from a door that is not in the list yet still gets a plate.
            fun doorOf(card: DeviceCard): Door =
                doors.firstOrNull { it.key == card.server.normalizedBase() }
                    ?: Door(card.server, DoorBadge.of(card.server, 0), card, emptyList())
            val onVideo = callCard != null || camera != null
            // A sub-screen covers the tabs; only the three main screens show the bar.
            val atTabs = !onVideo && !showSetup && peopleServer == null && accessServer == null && openDoor == null && !(tab == Tab.SETTINGS && doorForm)

            PorteroTheme(Appearance.from(appearance), Accent.from(accent)) {
                val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val view = LocalView.current
                SideEffect {
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = !dark && !onVideo
                        isAppearanceLightNavigationBars = !dark && !onVideo
                    }
                }
                BackHandler(enabled = atTabs && tab != Tab.DOORS) { tab = Tab.DOORS }

                // Android 15+ forces edge-to-edge, so without this the title bar
                // sits under the status bar and its buttons eat no touches. #10
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            when {
                                callCard != null -> Color(doorOf(callCard!!).badge.argb)
                                onVideo -> VideoScheme.background
                                else -> MaterialTheme.colorScheme.background
                            },
                        )
                        .safeDrawingPadding(),
                ) {
                  Column(Modifier.fillMaxSize()) {
                   Box(Modifier.weight(1f)) {
                    when {
                        // Never over a ringing call; otherwise first, so leaving it
                        // returns to whichever screen opened it.
                        showSetup && callCard == null && setupStatus != null -> SetupScreen(
                            status = setupStatus!!,
                            onFix = ::fixSetup,
                            onVendorConfirmed = { confirmed ->
                                scope.launch {
                                    app.settings.setVendorAutostartConfirmed(confirmed)
                                    refreshSetup()
                                }
                            },
                            onDone = {
                                showSetup = false
                                scope.launch { app.settings.markSetupSeen(SetupChecks.REVISION) }
                            },
                        )

                        callCard != null -> MaterialTheme(colorScheme = VideoScheme) {
                            val card = callCard!!
                            DoorbellCall(
                                api = app.api,
                                door = doorOf(card),
                                stream = card.device.stream,
                                allDoors = doors,
                                onAttend = { other -> other.doorbell?.let { callCard = it } },
                                onClose = { callCard = null },
                            )
                        }

                        camera != null -> MaterialTheme(colorScheme = VideoScheme) {
                            CameraScreen(
                                api = app.api,
                                server = camera!!.server,
                                device = camera!!.device,
                                onBack = { camera = null },
                            )
                        }

                        accessServer != null -> AccessScreen(
                            api = app.api,
                            server = accessServer!!,
                            startNew = accessFromSettings,
                            doorName = doors.firstOrNull { it.key == accessServer!!.normalizedBase() }?.title.orEmpty(),
                            onBack = {
                                if (accessFromSettings) {
                                    editDoor = accessServer
                                    tab = Tab.SETTINGS
                                }
                                accessServer = null
                                accessFromSettings = false
                            },
                        )

                        peopleServer == null && openDoor != null -> DoorScreen(
                            api = app.api,
                            door = openDoor!!,
                            cacheDir = cacheDir,
                            onBack = { doorKey = null },
                            onSettings = {
                                editDoor = openDoor!!.server
                                doorKey = null
                                tab = Tab.SETTINGS
                            },
                            onTalk = { callCard = it },
                            onPeople = { peopleServer = openDoor!!.server },
                            onAccess = { accessServer = openDoor!!.server },
                            onActivity = {
                                activityServer = openDoor!!.key
                                doorKey = null
                                tab = Tab.ACTIVITY
                            },
                        )

                        peopleServer != null -> PeopleScreen(
                            api = app.api,
                            server = peopleServer!!,
                            onBack = { peopleServer = null },
                        )

                        // Without this branch offering a way in, a clean install
                        // could never reach the settings screen. See issue #8.
                        servers.none { it.configured } && tab == Tab.DOORS -> Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        ) {
                            Text(stringResource(R.string.home_no_doorbell), color = MaterialTheme.colorScheme.onBackground)
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { tab = Tab.SETTINGS; addDoor = true }) {
                                Text(stringResource(R.string.home_add_server))
                            }
                        }

                        tab == Tab.SETTINGS -> SettingsScreen(
                            servers = servers,
                            // The tab bar is always there now, also on a clean install (#63).
                            onBack = null,
                            onChanged = {
                                scope.launch {
                                    servers = app.settings.servers.first()
                                    reload += 1
                                    if (servers.any { it.configured }) CallService.start(context)
                                }
                            },
                            updateState = updateState,
                            onCheckUpdates = updateViewModel::checkNow,
                            onShowUpdate = updateViewModel::showAnnouncement,
                            onSetup = { showSetup = true },
                            setupStatus = setupStatus,
                            appearance = Appearance.from(appearance),
                            onAppearance = { scope.launch { app.settings.setAppearance(it.wire) } },
                            accent = Accent.from(accent),
                            onAccent = { scope.launch { app.settings.setAccent(it.wire) } },
                            updateOnStart = updateOnStart,
                            onUpdateOnStart = { on -> scope.launch { app.settings.setUpdateCheckOnStart(on) } },
                            addNew = addDoor,
                            onAddConsumed = { addDoor = false },
                            edit = editDoor,
                            onEditConsumed = { editDoor = null },
                            onSubScreen = { doorForm = it },
                            onCreateAccess = {
                                accessFromSettings = true
                                accessServer = it
                            },
                        )

                        tab == Tab.ACTIVITY -> ActivityScreen(api = app.api, doors = doors, filter = activityServer, onFilter = { activityServer = it })

                        else -> HomeScreen(
                            api = app.api,
                            doors = doors,
                            loading = loading,
                            error = error,
                            cacheDir = cacheDir,
                            onOpen = { card ->
                                if (card.device.doorbell) doorKey = card.server.normalizedBase() else camera = card
                            },
                            onPeople = { peopleServer = it },
                            onTalk = { callCard = it },
                            onAddDoor = { tab = Tab.SETTINGS; addDoor = true },
                            onRefresh = { reload += 1 },
                            setupWarning = setupStatus?.ready == false,
                            onSetup = { showSetup = true },
                        )
                    }
                   }
                    if (atTabs) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            listOf(
                                Triple(Tab.DOORS, Icons.Filled.DoorFront, R.string.nav_doors),
                                Triple(Tab.ACTIVITY, Icons.Filled.History, R.string.nav_activity),
                                Triple(Tab.SETTINGS, Icons.Filled.Settings, R.string.nav_settings),
                            ).forEach { (value, icon, label) ->
                                NavigationBarItem(
                                    selected = tab == value,
                                    onClick = { tab = value },
                                    icon = { Icon(icon, contentDescription = null) },
                                    label = { Text(stringResource(label)) },
                                )
                            }
                        }
                    }
                  }

                    sharedServer?.let { shared ->
                        val existing = servers.firstOrNull { it.normalizedBase() == shared.normalizedBase() }
                        var adding by remember(shared) { mutableStateOf(false) }
                        var failure by remember(shared) { mutableStateOf<String?>(null) }
                        AlertDialog(
                            onDismissRequest = { if (!adding) sharedServer = null },
                            title = { Text(stringResource(if (existing == null) R.string.share_add_title else R.string.share_update_title)) },
                            text = {
                                Column {
                                    Text(
                                        if (existing == null) {
                                            stringResource(R.string.share_add_text, shared.name.ifBlank { "-" }, shared.baseUrl)
                                        } else {
                                            stringResource(R.string.share_update_text, existing.name.ifBlank { "-" }, shared.baseUrl)
                                        },
                                    )
                                    failure?.let {
                                        Spacer(Modifier.height(8.dp))
                                        Text(stringResource(R.string.share_add_failed, it), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(enabled = !adding, onClick = {
                                    adding = true
                                    failure = null
                                    scope.launch {
                                        val probe = runCatching { withContext(Dispatchers.IO) { app.api.devices(shared) } }
                                        if (probe.isSuccess) {
                                            val saved = app.settings.servers.first()
                                                .firstOrNull { it.normalizedBase() == shared.normalizedBase() }
                                            app.settings.upsert(ShareLink.merge(saved, shared))
                                            servers = app.settings.servers.first()
                                            reload += 1
                                            CallService.start(context)
                                            sharedServer = null
                                        } else {
                                            failure = probe.exceptionOrNull()?.message ?: ""
                                        }
                                        adding = false
                                    }
                                }) { Text(stringResource(if (existing == null) R.string.share_add_confirm else R.string.share_update_confirm)) }
                            },
                            dismissButton = {
                                TextButton(enabled = !adding, onClick = { sharedServer = null }) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            },
                        )
                    }

                    // The updater only shows by itself over the resting home screen: never over
                    // a ringing call, an active call, the camera or the settings (#22). When the
                    // user asks for it from the settings, it shows there too (#83).
                    val atRest = atTabs &&
                        (tab == Tab.DOORS || (tab == Tab.SETTINGS && updateState.requested))
                    if (atRest && updateState.update != null && !updateState.announced) {
                        UpdateDialog(
                            state = updateState,
                            onDownload = updateViewModel::download,
                            onInstall = updateViewModel::install,
                            onOpenRelease = { url ->
                                runCatching {
                                    startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            onLater = updateViewModel::dismissAnnouncement,
                            onSkip = updateViewModel::skip,
                            onCancelDownload = updateViewModel::cancelDownload,
                        )
                    }
                    if (atRest && updateState.needsInstallPermission) {
                        InstallPermissionDialog(
                            onAllow = updateViewModel::openInstallSettings,
                            onDismiss = updateViewModel::installPermissionHandled,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ShareLink.parse(intent.dataString)?.let { sharedServer = it }
    }

    /** A server received through a shared link, waiting for the user to accept it. */
    private var sharedServer by mutableStateOf<Server?>(null)

    /** The three screens of the bottom bar. */
    private enum class Tab { DOORS, ACTIVITY, SETTINGS }
}

@Suppress("unused")
private fun unusedDevice(d: Device) = d
