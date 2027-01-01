package app.portero

import app.portero.data.LocalNetwork
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class LocalNetworkTest {

    private fun local(address: String) = LocalNetwork.isLocal(InetAddress.getByName(address))

    @Test
    fun `private addresses are local`() {
        listOf("10.1.2.3", "172.16.0.1", "192.168.0.10", "169.254.1.1", "100.64.0.1", "fe80::1", "fd00::1")
            .forEach { assertTrue(it, local(it)) }
    }

    @Test
    fun `public and loopback addresses are not`() {
        listOf("203.0.113.9", "172.32.0.1", "100.128.0.1", "127.0.0.1", "::1", "2001:db8::1")
            .forEach { assertFalse(it, local(it)) }
    }

    @Test
    fun `a name counts by the address it has here`() {
        val url = "https://door.example.com:8443/"
        assertTrue(LocalNetwork.isLocal(url) { listOf(InetAddress.getByName("192.168.0.10")) })
        assertFalse(LocalNetwork.isLocal(url) { listOf(InetAddress.getByName("203.0.113.9")) })
        assertFalse(LocalNetwork.isLocal(url) { throw UnknownHostException(it) })
    }

    @Test
    fun `addresses in the url and mdns names work`() {
        assertTrue(LocalNetwork.isLocal("http://192.168.0.10:8080"))
        assertTrue(LocalNetwork.isLocal("http://[fd00::1]:8080"))
        assertTrue(LocalNetwork.isLocal("http://door.local") { error("must not resolve") })
        assertFalse(LocalNetwork.isLocal("not a url"))
    }
}
