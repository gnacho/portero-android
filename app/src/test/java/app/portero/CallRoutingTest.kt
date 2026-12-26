package app.portero

import android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
import android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
import android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
import android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
import android.media.AudioDeviceInfo.TYPE_USB_HEADSET
import android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET
import app.portero.media.CallRouting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallRoutingTest {
    private val phone = listOf(TYPE_BUILTIN_EARPIECE, TYPE_BUILTIN_SPEAKER)

    @Test
    fun `speaker by default and earpiece when asked`() {
        assertEquals(TYPE_BUILTIN_SPEAKER, CallRouting.pick(phone, speaker = true))
        assertEquals(TYPE_BUILTIN_EARPIECE, CallRouting.pick(phone, speaker = false))
    }

    @Test
    fun `a headset wins over the speaker choice`() {
        assertEquals(TYPE_WIRED_HEADSET, CallRouting.pick(phone + TYPE_WIRED_HEADSET, speaker = true))
        assertEquals(TYPE_BLUETOOTH_SCO, CallRouting.pick(phone + TYPE_USB_HEADSET + TYPE_BLUETOOTH_SCO, speaker = false))
        assertEquals(TYPE_BLE_HEADSET, CallRouting.pick(phone + TYPE_BLUETOOTH_SCO + TYPE_BLE_HEADSET, speaker = true))
    }

    @Test
    fun `falls back to whatever built-in output there is`() {
        assertEquals(TYPE_BUILTIN_SPEAKER, CallRouting.pick(listOf(TYPE_BUILTIN_SPEAKER), speaker = false))
        assertNull(CallRouting.pick(emptyList(), speaker = true))
    }

    @Test
    fun `only headsets count as headsets`() {
        assertTrue(CallRouting.isHeadset(TYPE_USB_HEADSET))
        assertFalse(CallRouting.isHeadset(TYPE_BUILTIN_SPEAKER))
        assertFalse(CallRouting.isHeadset(null))
    }
}
