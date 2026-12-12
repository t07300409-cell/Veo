package app.velo.bg

import android.app.NotificationManager
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.velo.R
import app.velo.VeloApp
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.RoutePrefix
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.InterfaceAddress
import java.net.NetworkInterface

/**
 * Реализация платформенного интерфейса libbox (sing-box 1.14.x):
 * открытие TUN через системный VpnService, защита исходящих сокетов,
 * монитор сети, списки интерфейсов, системные уведомления.
 */
class VeloPlatformInterface(private val service: VeloVpnService) : PlatformInterface {

    // ---------- Автодетект интерфейса: не пускаем трафик ядра в собственный TUN ----------

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        service.protect(fd)
    }

    // ---------- TUN ----------

    override fun openTun(options: TunOptions?): Int {
        options ?: error("sing-box: tun options отсутствуют")
        if (android.net.VpnService.prepare(service) != null) {
            error("android: нет разрешения на VPN")
        }

        val builder = service.Builder()
            .setSession("Velo")
            .setMtu(options.mtu)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        while (options.inet4Address.hasNext()) {
            val prefix = options.inet4Address.next()
            builder.addAddress(prefix.address(), prefix.prefix())
        }
        while (options.inet6Address.hasNext()) {
            val prefix = options.inet6Address.next()
            builder.addAddress(prefix.address(), prefix.prefix())
        }

        if (options.autoRoute) {
            if (options.dnsMode.value != Libbox.DNSModeDisabled) {
                while (options.dnsServerAddress.hasNext()) {
                    builder.addDnsServer(options.dnsServerAddress.next())
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val inet4RouteAddress = options.inet4RouteAddress
                if (inet4RouteAddress.hasNext()) {
                    while (inet4RouteAddress.hasNext()) {
                        builder.addRoute(inet4RouteAddress.next().toIpPrefix())
                    }
                } else {
                    builder.addRoute("0.0.0.0", 0)
                }

                val inet6RouteAddress = options.inet6RouteAddress
                if (inet6RouteAddress.hasNext()) {
                    while (inet6RouteAddress.hasNext()) {
                        builder.addRoute(inet6RouteAddress.next().toIpPrefix())
                    }
                } else {
                    builder.addRoute("::", 0)
                }

                while (options.inet4RouteExcludeAddress.hasNext()) {
                    builder.excludeRoute(options.inet4RouteExcludeAddress.next().toIpPrefix())
                }
                while (options.inet6RouteExcludeAddress.hasNext()) {
                    builder.excludeRoute(options.inet6RouteExcludeAddress.next().toIpPrefix())
                }
            } else {
                while (options.inet4RouteRange.hasNext()) {
                    val prefix = options.inet4RouteRange.next()
                    builder.addRoute(prefix.address(), prefix.prefix())
                }
                while (options.inet6RouteRange.hasNext()) {
                    val prefix = options.inet6RouteRange.next()
                    builder.addRoute(prefix.address(), prefix.prefix())
                }
            }

            while (options.includePackage.hasNext()) {
                try {
                    builder.addAllowedApplication(options.includePackage.next())
                } catch (_: Exception) {
                }
            }
            while (options.excludePackage.hasNext()) {
                try {
                    builder.addDisallowedApplication(options.excludePackage.next())
                } catch (_: Exception) {
                }
            }
        }

        val pfd = builder.establish()
            ?: error("android: не удалось создать TUN-интерфейс (разрешение VPN отозвано?)")
        service.fileDescriptor = pfd
        return pfd.fd
    }

    private fun RoutePrefix.toIpPrefix(): IpPrefix =
        IpPrefix(InetAddress.getByName(address()), prefix())

    // ---------- Владелец соединения (для списка соединений ядра) ----------

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String?,
        sourcePort: Int,
        destinationAddress: String?,
        destinationPort: Int,
    ): ConnectionOwner {
        val uid: Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cm = service.getSystemService(ConnectivityManager::class.java)
            cm?.getConnectionOwnerUid(
                ipProtocol,
                InetSocketAddress(sourceAddress, sourcePort),
                InetSocketAddress(destinationAddress, destinationPort),
            ) ?: Process.INVALID_UID
        } else {
            Libbox.findConnectionOwner(
                ipProtocol,
                sourceAddress ?: "",
                sourcePort,
                destinationAddress ?: "",
                destinationPort,
            ).userId
        }
        return ConnectionOwner().also { it.userId = uid }
    }

    // ---------- Монитор сети ----------

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {
        listener?.let { DefaultNetworkMonitor.setListener(it) }
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener?) {
        DefaultNetworkMonitor.setListener(null)
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val cm = service.getSystemService(ConnectivityManager::class.java)
        val javaInterfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val result = mutableListOf<io.nekohasekai.libbox.NetworkInterface>()

        for (network in cm?.allNetworks ?: emptyArray()) {
            val linkProperties = cm?.getLinkProperties(network) ?: continue
            val capabilities = cm.getNetworkCapabilities(network) ?: continue
            val javaInterface =
                javaInterfaces.firstOrNull { it.name == linkProperties.interfaceName } ?: continue

            val boxInterface = io.nekohasekai.libbox.NetworkInterface()
            boxInterface.name = linkProperties.interfaceName
            boxInterface.index = javaInterface.index
            runCatching { boxInterface.mtu = javaInterface.mtu }
            boxInterface.addresses = StringArray(
                javaInterface.interfaceAddresses.map { it.toPrefix() }.iterator(),
            )
            boxInterface.dnsServer = StringArray(
                linkProperties.dnsServers.mapNotNull { it.hostAddress }.iterator(),
            )
            boxInterface.gateway = StringArray(
                linkProperties.routes
                    .filter { it.destination.prefixLength == 0 }
                    .mapNotNull { it.gateway }
                    .filterNot { it.isAnyLocalAddress }
                    .mapNotNull { it.hostAddress }
                    .iterator(),
            )
            boxInterface.type = when {
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }
            boxInterface.flags = if (javaInterface.isLoopback) {
                OsConstants.IFF_UP or OsConstants.IFF_RUNNING or OsConstants.IFF_LOOPBACK
            } else {
                OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            }
            boxInterface.metered =
                !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            result.add(boxInterface)
        }
        return InterfaceArray(result.iterator())
    }

    private fun InterfaceAddress.toPrefix(): String {
        val host = (address as? Inet6Address)
            ?.let { Inet6Address.getByAddress(it.address).hostAddress }
            ?: address.hostAddress
        return "$host/$networkPrefixLength"
    }

    // ---------- Прочие возможности платформы (Velo их не использует) ----------

    override fun underNetworkExtension(): Boolean = false
    override fun includeAllNetworks(): Boolean = false

    override fun clearDNSCache() {}

    override fun readWIFIState(): WIFIState? = null
    override fun localDNSTransport(): LocalDNSTransport? = null

    override fun sendNotification(notification: Notification?) {
        notification ?: return
        val builder = NotificationCompat.Builder(service, VeloApp.CHANNEL_ALERTS)
            .setContentTitle(notification.title)
            .setContentText(notification.body)
            .setSmallIcon(R.drawable.ic_stat_velo)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        NotificationManagerCompat.from(service).notify(notification.typeID, builder.build())
    }

    override fun cancelNotification(identifier: String?, typeID: Int) {
        service.getSystemService(NotificationManager::class.java)?.cancel(typeID)
    }

    override fun startNeighborMonitor(listener: NeighborUpdateListener?) {}
    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) {}
    override fun registerMyInterface(name: String?) {}

    override fun usePlatformShell(): Boolean = false
    override fun checkPlatformShell() = error("shell не поддерживается")
    override fun openShellSession(
        user: PlatformUser?,
        command: String?,
        environ: StringIterator?,
        term: String?,
        rows: Int,
        cols: Int,
    ): ShellSession = error("shell не поддерживается")

    override fun lookupUser(username: String?): PlatformUser = error("lookupUser не поддерживается")
    override fun lookupSFTPServer(): String = error("SFTP не поддерживается")
    override fun readSystemSSHHostKey(): String = error("SSH не поддерживается")
    override fun tailscaleHostname(): String = "velo"
    override fun usePlatformBridge(): Boolean = false
    override fun createBridge(options: BridgeOptions?): BridgeSession =
        error("bridge не поддерживается")

    // ---------- Вспомогательные итераторы (gobind) ----------

    class StringArray(private val iterator: Iterator<String>) : StringIterator {
        override fun len(): Int = 0
        override fun hasNext(): Boolean = iterator.hasNext()
        override fun next(): String = iterator.next()
    }

    private class InterfaceArray(
        private val iterator: Iterator<io.nekohasekai.libbox.NetworkInterface>,
    ) : NetworkInterfaceIterator {
        override fun hasNext(): Boolean = iterator.hasNext()
        override fun next(): io.nekohasekai.libbox.NetworkInterface = iterator.next()
    }
}
