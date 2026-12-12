package app.velo.bg

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.nekohasekai.libbox.InterfaceUpdateListener
import java.net.NetworkInterface

/**
 * Монитор физической сети по умолчанию (не VPN): сообщает ядру sing-box имя
 * интерфейса, чтобы исходящие соединения (мост) привязывались к реальной сети
 * и не зацикливались в собственный TUN.
 */
object DefaultNetworkMonitor {

    private var appContext: Context? = null
    private var listener: InterfaceUpdateListener? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var defaultNetwork: Network? = null

    fun start(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        if (callback != null) return
        val cm = appContext?.getSystemService(ConnectivityManager::class.java) ?: return
        // До поднятия TUN активная сеть — физическая
        defaultNetwork = cm.activeNetwork
        val newCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onNetworkSeen(cm, network)
                notifyListener()
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                onNetworkSeen(cm, network)
                notifyListener()
            }

            override fun onLost(network: Network) {
                if (network == defaultNetwork) defaultNetwork = null
                notifyListener()
            }
        }
        try {
            cm.registerDefaultNetworkCallback(newCallback)
            callback = newCallback
        } catch (_: Exception) {
        }
        notifyListener()
    }

    fun stop(context: Context) {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        callback?.let { runCatching { cm?.unregisterNetworkCallback(it) } }
        callback = null
        listener?.updateDefaultInterface("", -1, false, false)
    }

    fun setListener(newListener: InterfaceUpdateListener?) {
        listener = newListener
        notifyListener()
    }

    private fun onNetworkSeen(cm: ConnectivityManager, network: Network) {
        val caps = cm.getNetworkCapabilities(network) ?: return
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
        defaultNetwork = network
    }

    private fun notifyListener() {
        val target = listener ?: return
        val cm = appContext?.getSystemService(ConnectivityManager::class.java)
        val network = defaultNetwork
        if (network == null || cm == null) {
            target.updateDefaultInterface("", -1, false, false)
            return
        }
        val linkProperties = cm.getLinkProperties(network)
        val name = linkProperties?.interfaceName
        if (name.isNullOrEmpty()) {
            target.updateDefaultInterface("", -1, false, false)
            return
        }
        val index = try {
            NetworkInterface.getByName(name)?.index ?: -1
        } catch (_: Exception) {
            -1
        }
        target.updateDefaultInterface(name, index, false, false)
    }
}
