package app.portero

import app.portero.data.SetupItem
import app.portero.data.SetupStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupStatusTest {

    private val allGood = SetupStatus(
        notifications = true,
        fullScreen = true,
        battery = true,
        vendorAutostart = true,
        microphone = true,
    )

    @Test
    fun everythingGrantedIsReady() {
        assertTrue(allGood.ready)
        assertTrue(allGood.blocking.isEmpty())
    }

    @Test
    fun microphoneNeverBlocksRinging() {
        val status = allGood.copy(microphone = false)
        assertTrue(status.ready)
        assertTrue(status.items.contains(SetupItem.MICROPHONE to false))
    }

    @Test
    fun eachRingingItemBlocks() {
        assertEquals(listOf(SetupItem.NOTIFICATIONS), allGood.copy(notifications = false).blocking)
        assertEquals(listOf(SetupItem.FULL_SCREEN), allGood.copy(fullScreen = false).blocking)
        assertEquals(listOf(SetupItem.BATTERY), allGood.copy(battery = false).blocking)
        assertEquals(listOf(SetupItem.VENDOR_AUTOSTART), allGood.copy(vendorAutostart = false).blocking)
    }

    @Test
    fun notApplicableItemsAreHidden() {
        val status = allGood.copy(fullScreen = null, vendorAutostart = null)
        assertEquals(
            listOf(SetupItem.NOTIFICATIONS, SetupItem.BATTERY, SetupItem.MICROPHONE),
            status.items.map { it.first },
        )
    }

    @Test
    fun honorWithNothingDoneListsAllInOrder() {
        val status = SetupStatus(false, false, false, false, false)
        assertFalse(status.ready)
        assertEquals(
            listOf(SetupItem.NOTIFICATIONS, SetupItem.FULL_SCREEN, SetupItem.BATTERY, SetupItem.VENDOR_AUTOSTART),
            status.blocking,
        )
    }

    @Test
    fun localNetworkBlocksOnlyWhereItApplies() {
        assertEquals(listOf(SetupItem.LOCAL_NETWORK), allGood.copy(localNetwork = false).blocking)
        assertTrue(allGood.copy(localNetwork = true).ready)
        assertFalse(allGood.items.any { it.first == SetupItem.LOCAL_NETWORK })
    }
}
