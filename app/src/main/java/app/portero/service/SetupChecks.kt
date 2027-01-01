package app.portero.service

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import app.portero.data.LocalNetwork
import app.portero.data.Server
import app.portero.data.SetupItem
import app.portero.data.SetupStatus
import app.portero.ui.localNetworkBlocked
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads what the phone grants today and opens the page that changes it. */
object SetupChecks {

    /** Bump when a step is added, so upgraded phones see the checklist once more. */
    const val REVISION = 2

    suspend fun read(context: Context, vendorConfirmed: Boolean, servers: List<Server>): SetupStatus {
        val notifications = context.getSystemService(NotificationManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        return SetupStatus(
            // A muted call channel is as silent as no permission at all. The
            // channel is missing before the service first ran, which is fine.
            notifications = notifications?.areNotificationsEnabled() == true &&
                granted(context, Manifest.permission.POST_NOTIFICATIONS, Build.VERSION_CODES.TIRAMISU) &&
                notifications.getNotificationChannel(CallService.CHANNEL_CALL)?.importance
                    != NotificationManager.IMPORTANCE_NONE,
            fullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                notifications?.canUseFullScreenIntent() == true
            } else {
                null
            },
            battery = power?.isIgnoringBatteryOptimizations(context.packageName) == true,
            vendorAutostart = if (VendorAutostart.targets(Build.MANUFACTURER).isNotEmpty()) vendorConfirmed else null,
            microphone = granted(context, Manifest.permission.RECORD_AUDIO, 0),
            localNetwork = if (Build.VERSION.SDK_INT >= LocalNetwork.SINCE_SDK && onLocalNetwork(servers)) {
                !localNetworkBlocked(context)
            } else {
                null
            },
        )
    }

    /** Runtime permission behind an item, or null when it is a settings page. */
    fun permissionFor(item: SetupItem): String? = when (item) {
        SetupItem.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null
        SetupItem.MICROPHONE -> Manifest.permission.RECORD_AUDIO
        SetupItem.LOCAL_NETWORK ->
            if (Build.VERSION.SDK_INT >= LocalNetwork.SINCE_SDK) Manifest.permission.ACCESS_LOCAL_NETWORK else null
        else -> null
    }

    /**
     * Opens the system page for an item. Used directly for settings-only items,
     * and for permissions once the runtime dialog no longer shows (Android stops
     * offering it after the user declined twice).
     */
    fun openSettings(context: Context, item: SetupItem) {
        val pkg = context.packageName
        val intent = when (item) {
            SetupItem.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            SetupItem.FULL_SCREEN -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$pkg"))
            } else {
                null
            }
            SetupItem.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg"))
            SetupItem.VENDOR_AUTOSTART -> {
                VendorAutostart.open(context, Build.MANUFACTURER)
                return
            }
            SetupItem.MICROPHONE, SetupItem.LOCAL_NETWORK -> null
        } ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        val launched = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!launched) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    private suspend fun onLocalNetwork(servers: List<Server>): Boolean = withContext(Dispatchers.IO) {
        servers.any { it.configured && LocalNetwork.isLocal(it.baseUrl) }
    }

    private fun granted(context: Context, permission: String, sinceSdk: Int): Boolean =
        Build.VERSION.SDK_INT < sinceSdk ||
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
