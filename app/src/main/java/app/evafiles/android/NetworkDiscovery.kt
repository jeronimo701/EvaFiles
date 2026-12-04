package app.evafiles.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/** Only DNS-SD advertisements, never scans addresses or attempts connections. */
@Suppress("DEPRECATION")
internal fun discoverSmb(context: Context, profiles: NetworkProfiles, onError: () -> Unit, onFound: (String) -> Unit): AutoCloseable {
    val network = profiles.wifiNetwork() ?: return AutoCloseable {}.also { onError() }
    val nm = context.getSystemService(NsdManager::class.java)
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val main = Handler(Looper.getMainLooper())
    val stopped = AtomicBoolean()
    val queue = ArrayDeque<NsdServiceInfo>()
    val seen = HashSet<String>()
    var inFlight = false
    val visibleNow = { !stopped.get() && profiles.wifiNetwork() == network }
    lateinit var advance: () -> Unit
    advance = next@{
        if (!visibleNow() || inFlight || queue.isEmpty()) return@next
        inFlight = true
        val service = queue.removeFirst()
        fun done(resolved: NsdServiceInfo?) {
            main.post {
                inFlight = false
                if (visibleNow()) {
                    val host = resolved?.host?.hostAddress
                    if (resolved?.port == 445 && host != null && '%' !in host) onFound(host)
                    advance()
                }
            }
        }
        try {
            nm.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = done(null)
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) = done(serviceInfo)
            })
        } catch (_: RuntimeException) { done(null) }
    }
    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) = Unit
        override fun onDiscoveryStopped(serviceType: String) = Unit
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { if (!stopped.get()) onError() }
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { stopped.set(true) }
        override fun onServiceLost(serviceInfo: NsdServiceInfo) { main.post { seen.remove(serviceInfo.serviceName) } }
        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            main.post {
                if (visibleNow() && seen.size < 100 && seen.add(serviceInfo.serviceName)) {
                    queue.addLast(serviceInfo)
                    advance()
                }
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 33) {
        nm.discoverServices("_smb._tcp.", NsdManager.PROTOCOL_DNS_SD, network, context.mainExecutor, listener)
    } else if (cm.activeNetwork == network) {
        nm.discoverServices("_smb._tcp.", NsdManager.PROTOCOL_DNS_SD, listener)
    } else return AutoCloseable {}.also { onError() }
    return AutoCloseable {
        if (stopped.compareAndSet(false, true)) runCatching { nm.stopServiceDiscovery(listener) }
    }
}
