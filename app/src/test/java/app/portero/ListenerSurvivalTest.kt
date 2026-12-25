package app.portero

import app.portero.service.BootReceiver
import app.portero.service.ListenerWatchdog
import app.portero.service.VendorAutostart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerSurvivalTest {

    @Test
    fun restartsAfterBootUpdateAndWatchdog() {
        assertTrue(BootReceiver.shouldStart("android.intent.action.BOOT_COMPLETED"))
        assertTrue(BootReceiver.shouldStart("android.intent.action.MY_PACKAGE_REPLACED"))
        assertTrue(BootReceiver.shouldStart(ListenerWatchdog.ACTION))
    }

    @Test
    fun ignoresOtherBroadcasts() {
        assertFalse(BootReceiver.shouldStart(null))
        assertFalse(BootReceiver.shouldStart("android.intent.action.PACKAGE_REPLACED"))
        assertFalse(BootReceiver.shouldStart("android.intent.action.SCREEN_ON"))
    }

    @Test
    fun watchdogIsInexactQuarterHour() {
        assertEquals(15 * 60 * 1_000L, ListenerWatchdog.INTERVAL_MS)
    }

    @Test
    fun honorTriesItsOwnScreensFirst() {
        val targets = VendorAutostart.targets("HONOR")
        assertEquals("com.hihonor.systemmanager", targets.first().pkg)
        assertTrue(targets.any { it.pkg == "com.huawei.systemmanager" })
    }

    @Test
    fun vendorMatchIsCaseAndSpaceInsensitive() {
        assertEquals(VendorAutostart.targets("huawei"), VendorAutostart.targets(" HUAWEI "))
        assertTrue(VendorAutostart.targets("Redmi").isNotEmpty())
    }

    @Test
    fun otherVendorsNeedNothing() {
        assertTrue(VendorAutostart.targets("Google").isEmpty())
        assertTrue(VendorAutostart.targets("samsung").isEmpty())
        assertTrue(VendorAutostart.targets(null).isEmpty())
    }
}
