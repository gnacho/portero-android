package app.portero.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Vendor screens where the user lets an app keep running in the background.
 *
 * On these systems the standard battery optimisation exemption is not enough:
 * Honor's iAware "SmartClean" was seen killing the listener eight times while
 * the app was on the allowlist. Only the vendor's own "app launch" switch stops
 * it, and there is no API for that, so the app can only open the screen.
 */
object VendorAutostart {

    data class Target(val pkg: String, val cls: String)

    private val HONOR = listOf(
        Target("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        Target("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"),
    )
    private val HUAWEI = listOf(
        Target("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        Target("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
        Target("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
    )
    private val XIAOMI = listOf(
        Target("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
    )

    /** Screens to try, best first. Empty when the vendor needs nothing extra. */
    fun targets(manufacturer: String?): List<Target> = when (manufacturer?.trim()?.lowercase()) {
        "honor" -> HONOR + HUAWEI
        "huawei" -> HUAWEI
        "xiaomi", "redmi", "poco" -> XIAOMI
        else -> emptyList()
    }

    /** Opens the first vendor screen that exists, else the app's details page. */
    fun open(context: Context, manufacturer: String?) {
        for (target in targets(manufacturer)) {
            val intent = Intent()
                .setComponent(ComponentName(target.pkg, target.cls))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
