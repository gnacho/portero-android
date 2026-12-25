package app.portero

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
import androidx.compose.material3.darkColorScheme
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
import app.portero.ui.HistoryScreen
import app.portero.ui.PeopleScreen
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
            var showSettings by remember { mutableStateOf(false) }
            var callCard by remember { mutableStateOf<DeviceCard?>(null) }
            var camera by remember { mutableStateOf<DeviceCard?>(null) }
            var historyServer by remember { mutableStateOf<Server?>(null) }
            var peopleServer by remember { mutableStateOf<Server?>(null) }
            var reload by remember { mutableStateOf(0) }
            var showSetup by remember { mutableStateOf(false) }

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
            LaunchedEffect(Unit) { updateViewModel.checkOnStart() }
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

            MaterialTheme(colorScheme = darkScheme) {
                // Android 15+ forces edge-to-edge, so without this the title bar
                // sits under the status bar and its buttons eat no touches. #10
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0xFF0B0F14))
                        .safeDrawingPadding(),
                ) {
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

                        showSettings -> SettingsScreen(
                            servers = servers,
                            onBack = { showSettings = false },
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
                        )

                        peopleServer != null -> PeopleScreen(
                            api = app.api,
                            server = peopleServer!!,
                            onBack = { peopleServer = null },
                        )

                        historyServer != null -> HistoryScreen(
                            api = app.api,
                            server = historyServer!!,
                            onBack = { historyServer = null },
                        )

                        camera != null -> CameraScreen(
                            api = app.api,
                            server = camera!!.server,
                            device = camera!!.device,
                            onBack = { camera = null },
                        )

                        callCard != null -> {
                            val card = callCard!!
                            DoorbellCall(
                                api = app.api,
                                server = card.server,
                                stream = card.device.stream,
                                onDismissRing = ::dismissRing,
                                onClose = { callCard = null },
                            )
                        }

                        // Without this branch offering a way in, a clean install
                        // could never reach the settings screen. See issue #8.
                        servers.none { it.configured } -> Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        ) {
                            Text(stringResource(R.string.home_no_doorbell), color = Color.White)
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { showSettings = true }) {
                                Text(stringResource(R.string.home_add_server))
                            }
                        }

                        else -> HomeScreen(
                            api = app.api,
                            cards = cards,
                            loading = loading,
                            error = error,
                            cacheDir = cacheDir,
                            onOpen = { card ->
                                if (card.device.doorbell) callCard = card else camera = card
                            },
                            onHistory = { historyServer = it },
                            onPeople = { peopleServer = it },
                            onSettings = { showSettings = true },
                            onRefresh = { reload += 1 },
                            setupWarning = setupStatus?.ready == false,
                            onSetup = { showSetup = true },
                        )
                    }

                    sharedServer?.let { shared ->
                        var adding by remember(shared) { mutableStateOf(false) }
                        var failure by remember(shared) { mutableStateOf<String?>(null) }
                        AlertDialog(
                            onDismissRequest = { if (!adding) sharedServer = null },
                            title = { Text(stringResource(R.string.share_add_title)) },
                            text = {
                                Column {
                                    Text(stringResource(R.string.share_add_text, shared.name.ifBlank { "-" }, shared.baseUrl))
                                    failure?.let {
                                        Spacer(Modifier.height(8.dp))
                                        Text(stringResource(R.string.share_add_failed, it), color = Color(0xFFFFB4A8))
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
                                            app.settings.upsert(shared)
                                            servers = app.settings.servers.first()
                                            reload += 1
                                            CallService.start(context)
                                            sharedServer = null
                                        } else {
                                            failure = probe.exceptionOrNull()?.message ?: ""
                                        }
                                        adding = false
                                    }
                                }) { Text(stringResource(R.string.share_add_confirm)) }
                            },
                            dismissButton = {
                                TextButton(enabled = !adding, onClick = { sharedServer = null }) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            },
                        )
                    }

                    // The updater only ever shows over the resting home screen: never over a
                    // ringing call, an active call, the camera or the settings. #22
                    val atRest = !showSetup && !showSettings && camera == null && callCard == null && historyServer == null &&
                        servers.any { it.configured }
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

    private fun dismissRing() {
        startService(Intent(this, CallService::class.java).setAction(CallService.ACTION_DISMISS))
    }

    companion object {
        internal val darkScheme = darkColorScheme(
            primary = Color(0xFF3F8CFF),
            background = Color(0xFF0B0F14),
            surface = Color(0xFF141A22),
        )
    }
}

@Suppress("unused")
private fun unusedDevice(d: Device) = d
