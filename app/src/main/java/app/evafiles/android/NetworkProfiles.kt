package app.evafiles.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import javax.net.SocketFactory

enum class NetworkProtocol(val defaultPort: Int) {
    SMB(445), SFTP(22), FTP(21), FTPS(21)
}

data class NetworkShare(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val protocol: NetworkProtocol,
    val host: String,
    val port: Int = protocol.defaultPort,
    val user: String = "",
    val root: String = "",
    val wifiKey: String? = null,
    val expectedHostKey: String? = null
)

data class NetworkEntry(val name: String, val isDirectory: Boolean, val size: Long?, val modified: Long?, val created: Long? = null)

internal class NetworkProfiles(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("eva_network_shares_v1", Context.MODE_PRIVATE)
    private val cm = app.getSystemService(ConnectivityManager::class.java)
    private val wm = app.getSystemService(WifiManager::class.java)

    @Suppress("DEPRECATION")
    fun wifiNetwork(): Network? {
        fun isWifi(n: Network) = cm.getNetworkCapabilities(n)?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } == true
        return cm.activeNetwork?.takeIf(::isWifi) ?: cm.allNetworks.filter(::isWifi).singleOrNull()
    }

    @Suppress("DEPRECATION")
    private fun wifi(): Pair<Network, String>? = try {
        val first = wifiNetwork()
        val info = wm.connectionInfo
        val network = wifiNetwork()
        val ssid = info.ssid?.removeSurrounding("\"")
        val bssid = info.bssid?.lowercase()
        if (network == null || first != network || ssid.isNullOrBlank() || ssid == "<unknown ssid>" ||
            bssid.isNullOrBlank() || bssid == "02:00:00:00:00:00" || bssid == "00:00:00:00:00:00") null
        else {
            val digest = MessageDigest.getInstance("SHA-256").digest(("$ssid\u0000$bssid").toByteArray())
            network to digest.joinToString("") { "%02x".format(it.toInt() and 255) }
        }
    } catch (_: SecurityException) { null }

    fun currentWifiKey(): String? = wifi()?.second

    fun saved(): List<NetworkShare> = synchronized(lock) { read() }
    fun visible(): List<NetworkShare> = currentWifiKey().let { k -> saved().filter { allowsWifi(it.wifiKey, k) } }

    fun save(share: NetworkShare) = synchronized(lock) {
        validateEndpoint(share)
        val all = read().filterNot { it.id == share.id } + share
        require(all.size <= 100) { "Можно сохранить не более 100 подключений." }
        write(all)
    }

    fun remove(id: String) = synchronized(lock) { write(read().filterNot { it.id == id }) }

    fun pin(share: NetworkShare): NetworkShare =
        share.copy(wifiKey = currentWifiKey() ?: throw IOException(
            "Wi-Fi не распознан. Включи Wi-Fi и разреши точное местоположение."
        )).also(::save)

    fun scope(share: NetworkShare): NetworkScope {
        val pin = share.wifiKey ?: return NetworkScope(null) {}
        val selected = wifi()?.takeIf { it.second == pin }?.first
            ?: throw IOException("Подключись к Wi-Fi, к которому привязана эта папка.")
        return NetworkScope(selected) {
            if (wifi()?.let { it.first == selected && it.second == pin } != true) {
                throw IOException("Сеть изменилась. Передача остановлена.")
            }
        }
    }

    private fun read(): List<NetworkShare> {
        val array = JSONArray(prefs.getString("servers", "[]") ?: "[]")
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                add(NetworkShare(
                    id = o.getString("id"), label = o.getString("label"),
                    protocol = NetworkProtocol.valueOf(o.getString("protocol")),
                    host = o.getString("host"), port = o.getInt("port"), user = o.getString("user"),
                    root = o.getString("root"), wifiKey = o.optString("wifiKey").ifBlank { null },
                    expectedHostKey = o.optString("hostKey").ifBlank { null }
                ))
            }
        }
    }

    private fun write(shares: List<NetworkShare>) {
        val array = JSONArray()
        for (s in shares) array.put(JSONObject()
            .put("id", s.id).put("label", s.label).put("protocol", s.protocol.name)
            .put("host", s.host).put("port", s.port).put("user", s.user).put("root", s.root)
            .put("wifiKey", s.wifiKey ?: "").put("hostKey", s.expectedHostKey ?: ""))
        prefs.edit().putString("servers", array.toString()).apply()
    }

    companion object { private val lock = Any() }
}

internal fun allowsWifi(pin: String?, active: String?) = pin == null || pin == active

internal fun isNetworkName(s: String) =
    s.isNotEmpty() && s !in setOf(".", "..") && s.none { it == '/' || it == '\\' || it.isISOControl() }

internal fun validateEndpoint(share: NetworkShare) {
    require(share.host.isNotBlank() && share.host.length <= 253 &&
        share.host.none { it.isWhitespace() || it.isISOControl() || it in "/\\@?#%" } &&
        share.port in 1..65535) { "Укажи имя сервера или IP и корректный порт." }
    require(share.user.none(Char::isISOControl)) { "Проверь имя пользователя." }
    require(networkRoot(share).all(::isNetworkName)) { "Некорректная папка подключения." }
}

internal fun networkRoot(share: NetworkShare): List<String> =
    share.root.trim('/', '\\').split('/', '\\').filter(String::isNotEmpty)

internal class NetworkScope(private val network: Network?, private val verify: () -> Unit) {
    fun check() {
        if (Thread.currentThread().isInterrupted) throw IOException("Операция отменена.")
        verify()
    }

    fun resolve(host: String): InetAddress {
        check()
        return network?.getByName(host) ?: InetAddress.getByName(host)
    }

    fun bind(socket: Socket): Socket {
        check()
        try {
            network?.bindSocket(socket)
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    fun socketFactory() = object : SocketFactory() {
        override fun createSocket(): Socket {
            check()
            return network?.socketFactory?.createSocket() ?: Socket()
        }
        override fun createSocket(host: String, port: Int): Socket = connect(resolve(host), port)
        override fun createSocket(address: InetAddress, port: Int): Socket = connect(address, port)
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket =
            connect(resolve(host), port, InetSocketAddress(local, localPort))
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket =
            connect(host, port, InetSocketAddress(local, localPort))
        private fun connect(address: InetAddress, port: Int, local: InetSocketAddress? = null): Socket {
            val s = createSocket()
            try {
                if (local != null) s.bind(local)
                s.connect(InetSocketAddress(address, port), 8000)
                check()
                return s
            } catch (e: Exception) {
                runCatching { s.close() }
                throw e
            }
        }
    }
}
