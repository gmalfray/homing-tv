package io.github.gmalfray.homing.data.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer

/** Le Wi-Fi (ou le câble) de la maison, même quand Android fait passer Internet par la 4G ou un VPN. */
internal class LocalNetwork(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    @Suppress("DEPRECATION") // Le remplaçant ne répond qu'après coup, pour un réseau déjà là.
    private fun home(): Network? = manager.allNetworks.firstOrNull { network ->
        val able = manager.getNetworkCapabilities(network) ?: return@firstOrNull false
        !able.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            (able.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || able.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }

    val available: Boolean get() = home() != null

    /** Adresses qui touchent tous les appareils du réseau. */
    fun broadcasts(): List<InetAddress> {
        val own = home()?.let(manager::getLinkProperties)?.linkAddresses.orEmpty().firstOrNull { it.address is Inet4Address } ?: return emptyList()
        return listOfNotNull(broadcastOf(own.address, own.prefixLength), InetAddress.getByAddress(ByteArray(4) { -1 }))
    }

    fun bind(socket: DatagramSocket) {
        home()?.bindSocket(socket)
    }

    /** Adresse du téléphone que voit [host], à lui donner pour qu'il nous rappelle. */
    fun addressToward(host: String): InetAddress = DatagramSocket().use { socket ->
        bind(socket)
        // N'envoie rien : choisit seulement le chemin.
        socket.connect(InetSocketAddress(host, 9))
        socket.localAddress
    }
}

/** 192.168.0.18/24 rend 192.168.0.255. */
internal fun broadcastOf(address: InetAddress, prefix: Int): InetAddress? {
    if (prefix !in 1..30) return null
    val bits = ByteBuffer.wrap(address.address).int or (-1 ushr prefix)
    return InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(bits).array())
}
