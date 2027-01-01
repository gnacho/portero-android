package app.portero.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.portero.data.LocalNetwork
import app.portero.data.Server
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Whether Android still blocks the local network for this app. */
fun localNetworkBlocked(context: Context): Boolean =
    Build.VERSION.SDK_INT >= LocalNetwork.SINCE_SDK &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) !=
        PackageManager.PERMISSION_GRANTED

/**
 * Asks for the local network before connecting to a server that is on it, and
 * says whether the connection can go ahead. Without the permission it would only
 * time out.
 */
@Composable
fun rememberLocalNetworkAccess(): suspend (Server) -> Boolean {
    val context = LocalContext.current
    var answer by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        answer?.complete(granted)
    }
    return remember(context, launcher) {
        { server ->
            if (localNetworkBlocked(context) && withContext(Dispatchers.IO) { LocalNetwork.isLocal(server.baseUrl) }) {
                val asked = CompletableDeferred<Boolean>().also { answer = it }
                launcher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                asked.await()
            } else {
                true
            }
        }
    }
}
