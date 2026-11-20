package app.gooz.android.transfer

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.UUID

class AndroidLanPairs(context: Context) : LanPairStore {
    private val prefs = context.getSharedPreferences("lan-pair", Context.MODE_PRIVATE)
    override val deviceId: String = prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().also {
        check(prefs.edit().putString("deviceId", it).commit())
    }
    override fun read(): PairedDevice? {
        val id = prefs.getString("clientId", null) ?: return null
        val secret = prefs.getString("secret", null) ?: return null
        return PairedDevice(id, LanCrypto.decode(secret))
    }
    override fun save(pair: PairedDevice) {
        check(prefs.edit().putString("clientId", pair.clientId).putString("secret", LanCrypto.encode(pair.secret)).commit())
    }
    fun forget() { check(prefs.edit().remove("clientId").remove("secret").commit()) }
}

fun localWifiAddress(context: Context): InetAddress? {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    fun valid(address: InetAddress) = address is Inet4Address && address.isSiteLocalAddress && !address.isLoopbackAddress
    @Suppress("DEPRECATION")
    val networkAddress = manager.allNetworks.asSequence().filter { network ->
        manager.getNetworkCapabilities(network)?.let {
            // VPNs can report their underlying Wi-Fi transport too; their tunnel address is not reachable from the PC.
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        } == true
    }.flatMap { manager.getLinkProperties(it)?.linkAddresses.orEmpty().asSequence() }.map { it.address }.firstOrNull(::valid)
    if (networkAddress != null) return networkAddress
    // Hotspot interfaces are not always returned as ConnectivityManager networks.
    return NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && it.name.matches(Regex("(?:wlan|ap|swlan|eth)\\d+")) }
        .flatMap { it.inetAddresses.toList() }.firstOrNull(::valid)
}
