package app.portero.data

import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI

/** Which servers Android 17 counts as local network, and so needs a permission for. */
object LocalNetwork {

    /** First Android version that asks for ACCESS_LOCAL_NETWORK. */
    const val SINCE_SDK = 37

    /**
     * Whether the server is reached through the local network. A public name can
     * point to a private address at home, so the name is resolved: call it off
     * the main thread.
     */
    fun isLocal(baseUrl: String, resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }): Boolean {
        val host = runCatching { URI(baseUrl.trim()).host }.getOrNull()?.removeSurrounding("[", "]") ?: return false
        if (host.endsWith(".local", ignoreCase = true)) return true
        return runCatching { resolve(host) }.getOrDefault(emptyList()).any(::isLocal)
    }

    fun isLocal(address: InetAddress): Boolean {
        if (address.isLoopbackAddress) return false
        if (address.isSiteLocalAddress || address.isLinkLocalAddress) return true
        val first = address.address[0].toInt() and 0xff
        val second = address.address[1].toInt() and 0xff
        return if (address is Inet4Address) {
            first == 100 && second in 64..127 // 100.64.0.0/10
        } else {
            first and 0xfe == 0xfc // fc00::/7
        }
    }
}
