package app.portero

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.portero.data.Device
import app.portero.data.Server
import app.portero.data.ShareLink
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import app.portero.service.CallService
import app.portero.ui.CallScreen
import app.portero.ui.CameraScreen
import app.portero.ui.DeviceCard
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
    ) { }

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
        requestPermissionsIfNeeded()
        requestBatteryExemption()
        requestFullScreenIntentPermission()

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

            val updateState by updateViewModel.state.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                servers = app.settings.servers.first()
                if (servers.any { it.configured }) CallService.start(context)
                val requested = intent.getStringExtra(EXTRA_SERVER)
                if (intent.getBooleanExtra(EXTRA_INCOMING, false)) {
                    val server = servers.firstOrNull { it.normalizedBase() == requested } ?: servers.firstOrNull()
                    if (server != null) {
                        callCard = DeviceCard(
                            server,
                            Device(id = "portero", name = server.name, kind = "doorbell", stream = "hikvision-doorbell"),
                        )
                    }
                }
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
                            // The tone keeps playing while the call screen waits,
                            // like a phone call. It stops when the user answers or
                            // rejects, or when the state stops being ringing. #12
                            val card = callCard!!
                            val vm = remember(card.server) { CallViewModel(app.api, card.server) }
                            val state by vm.state.collectAsStateWithLifecycle()
                            CallScreen(
                                url = card.server.hlsUrl(card.device.stream.ifBlank { "hikvision-doorbell" }),
                                token = card.server.token,
                                state = state,
                                onAnswer = { dismissRing(); vm.answer() },
                                onHangup = { dismissRing(); vm.hangup() },
                                onBack = { dismissRing(); callCard = null },
                                onOpenDoor = vm::openDoor,
                                onToggleMic = vm::toggleMic,
                                onKeepOpen = vm::keepOpenDoor,
                                onResume = vm::resumeDoor,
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
                    val atRest = !showSettings && camera == null && callCard == null && historyServer == null &&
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
        // Without setIntent() the recreated activity would read the intent the
        // task was originally launched with and miss the call. See issue #11.
        setIntent(intent)
        ShareLink.parse(intent.dataString)?.let { sharedServer = it }
        if (intent.getBooleanExtra(EXTRA_INCOMING, false)) recreate()
    }

    /** A server received through a shared link, waiting for the user to accept it. */
    private var sharedServer by mutableStateOf<Server?>(null)

    private fun dismissRing() {
        startService(Intent(this, CallService::class.java).setAction(CallService.ACTION_DISMISS))
    }

    private fun requestBatteryExemption() {
        val power = getSystemService(PowerManager::class.java)
        if (power.isIgnoringBatteryOptimizations(packageName)) return
        val intent = Intent(
            AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(intent) }
    }

    /**
     * Since Android 14 the full-screen intent permission is only auto-granted to
     * calling and alarm apps, and the user can revoke it. Without it the incoming
     * call is downgraded to a banner, so send the user to the settings page.
     */
    private fun requestFullScreenIntentPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val notifications = getSystemService(NotificationManager::class.java) ?: return
        if (notifications.canUseFullScreenIntent()) return
        val intent = Intent(
            AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(intent) }
    }

    private fun requestPermissionsIfNeeded() {
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wanted += Manifest.permission.POST_NOTIFICATIONS
        }
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permissions.launch(missing.toTypedArray())
    }

    companion object {
        const val EXTRA_INCOMING = "incoming_call"
        const val EXTRA_SERVER = "server"
        private val darkScheme = darkColorScheme(
            primary = Color(0xFF3F8CFF),
            background = Color(0xFF0B0F14),
            surface = Color(0xFF141A22),
        )
    }
}

@Suppress("unused")
private fun unusedDevice(d: Device) = d
