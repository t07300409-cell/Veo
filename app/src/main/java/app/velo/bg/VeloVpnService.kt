package app.velo.bg

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.velo.MainActivity
import app.velo.R
import app.velo.VeloApp
import app.velo.core.ConfigBuilder
import app.velo.core.RulesRepository
import app.velo.core.SettingsStore
import app.velo.core.SpeedFormat
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.SystemProxyStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Локальный VPN-сервис Velo. Стандартный VpnService используется ТОЛЬКО для
 * перехвата трафика внутри телефона: пакеты обрабатываются ядром sing-box
 * (libbox) локально — YouTube идёт напрямую с фрагментацией TLS, нейросети —
 * через собственный облачный мост пользователя. Внешнего VPN-сервера нет.
 */
class VeloVpnService : VpnService(), CommandServerHandler {

    companion object {
        const val ACTION_CLOSE = "app.velo.action.CLOSE"
        const val ACTION_RELOAD = "app.velo.action.RELOAD"
        private const val NOTIFICATION_ID = 1
        private const val CONFIG_FILE = "velo_config.json"
    }

    var fileDescriptor: ParcelFileDescriptor? = null

    private lateinit var commandServer: CommandServer
    private var boxRunning = false
    private var receiverRegistered = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_CLOSE -> stopCore()
                ACTION_RELOAD -> serviceScope.launch { reload() }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CLOSE -> {
                stopCore()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> {
                if (boxRunning) {
                    serviceScope.launch { reload() }
                } else {
                    startCore()
                }
                return START_NOT_STICKY
            }
        }
        if (VpnController.status.value == VpnController.Status.Stopped) {
            startCore()
        }
        return START_NOT_STICKY
    }

    private fun startCore() {
        if (boxRunning) return
        VpnController.status.value = VpnController.Status.Starting

        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                closeReceiver,
                IntentFilter().apply {
                    addAction(ACTION_CLOSE)
                    addAction(ACTION_RELOAD)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }

        startForegroundCompat(
            getString(R.string.notification_status_title),
            getString(R.string.notification_starting),
        )

        serviceScope.launch {
            try {
                setupLibbox()
                DefaultNetworkMonitor.start(applicationContext)
                commandServer = CommandServer(this@VeloVpnService, VeloPlatformInterface(this@VeloVpnService))
                commandServer.start()
                reload()
                VpnController.status.value = VpnController.Status.Started
                startMonitor()
            } catch (e: Exception) {
                fail(e.message ?: "Неизвестная ошибка запуска")
            }
        }
    }

    /** Генерация конфига из текущих настроек и правил + запуск/перезагрузка ядра. */
    private suspend fun reload() {
        try {
            val settings = SettingsStore.current(applicationContext)
            val rules = RulesRepository.load(applicationContext)
            val config = ConfigBuilder.build(applicationContext, settings, rules)
            File(applicationContext.filesDir, CONFIG_FILE).writeText(config)

            val overrideOptions = OverrideOptions().apply {
                autoRedirect = false
                // Per-App Split Tunneling: исключённые приложения вообще не попадают в TUN
                excludePackage = VeloPlatformInterface.StringArray(
                    (settings.excludedPackages - packageName).toSortedSet().iterator(),
                )
            }
            if (::commandServer.isInitialized) {
                commandServer.startOrReloadService(config, overrideOptions)
                boxRunning = true
            }
        } catch (e: Exception) {
            fail(e.message ?: "Ошибка конфигурации")
        }
    }

    private fun stopCore() {
        if (VpnController.status.value == VpnController.Status.Stopped) {
            stopSelf()
            return
        }
        VpnController.status.value = VpnController.Status.Stopping
        monitorJob?.cancel()
        serviceScope.launch {
            runCatching { fileDescriptor?.close() }
            fileDescriptor = null
            runCatching { if (::commandServer.isInitialized) commandServer.closeService() }
            runCatching { if (::commandServer.isInitialized) commandServer.close() }
            boxRunning = false
            DefaultNetworkMonitor.stop(applicationContext)
            VpnController.resetTraffic()
            withContext(Dispatchers.Main) {
                VpnController.status.value = VpnController.Status.Stopped
                ServiceCompat.stopForeground(this@VeloVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun fail(message: String) {
        VpnController.error.value = message
        runCatching { fileDescriptor?.close() }
        fileDescriptor = null
        runCatching {
            if (::commandServer.isInitialized) {
                commandServer.closeService()
                commandServer.close()
            }
        }
        boxRunning = false
        withContext(Dispatchers.Main) {
            VpnController.status.value = VpnController.Status.Stopped
            ServiceCompat.stopForeground(this@VeloVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun setupLibbox() {
        Libbox.setup(
            SetupOptions().apply {
                basePath = filesDir.absolutePath
                workingPath = (getExternalFilesDir(null) ?: filesDir).absolutePath
                tempPath = cacheDir.absolutePath
                logMaxLines = 3000
                debug = false
                appVersion = app.velo.BuildConfig.VERSION_CODE.toString()
                appMarketingVersion = app.velo.BuildConfig.VERSION_NAME
            },
        )
    }

    // ---------- Мониторинг скорости (счётчики TUN-интерфейса) ----------

    private fun startMonitor() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            var lastRx = -1L
            var lastTx = -1L
            while (isActive) {
                delay(1000)
                val (rx, tx) = readTunCounters()
                if (lastRx >= 0) {
                    val down = (rx - lastRx).coerceAtLeast(0)
                    val up = (tx - lastTx).coerceAtLeast(0)
                    VpnController.downlinkSpeed.value = down
                    VpnController.uplinkSpeed.value = up
                    VpnController.totalDown.value += down
                    VpnController.totalUp.value += up
                    updateNotification()
                }
                lastRx = rx
                lastTx = tx
            }
        }
    }

    private fun readTunCounters(): Pair<Long, Long> {
        return try {
            val netDir = File("/sys/class/net")
            val tun = netDir.listFiles()?.firstOrNull { it.name.startsWith("tun") }
                ?: return 0L to 0L
            val rx = runCatching {
                File(tun, "statistics/rx_bytes").readText().trim().toLong()
            }.getOrDefault(0L)
            val tx = runCatching {
                File(tun, "statistics/tx_bytes").readText().trim().toLong()
            }.getOrDefault(0L)
            rx to tx
        } catch (_: Exception) {
            0L to 0L
        }
    }

    // ---------- Уведомление ----------

    private fun startForegroundCompat(title: String, text: String) {
        val notification = buildNotification(title, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, 0)
        }
    }

    private fun buildNotification(title: String, text: String) =
        NotificationCompat.Builder(this, VeloApp.CHANNEL_STATUS)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_velo)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()

    private fun updateNotification() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val text = getString(
            R.string.notif_stats_format,
            SpeedFormat.bitsPerSecond(VpnController.downlinkSpeed.value),
            SpeedFormat.bitsPerSecond(VpnController.uplinkSpeed.value),
        )
        NotificationManagerCompat.from(this)
            .notify(NOTIFICATION_ID, buildNotification(getString(R.string.notification_status_title), text))
    }

    // ---------- Обратные вызовы ядра sing-box ----------

    override fun serviceStop() {
        stopCore()
    }

    override fun serviceReload() {
        serviceScope.launch { reload() }
    }

    override fun getSystemProxyStatus(): SystemProxyStatus? = null

    override fun setSystemProxyEnabled(enabled: Boolean) {}

    override fun triggerNativeCrash() {}

    override fun writeDebugMessage(message: String?) {
        android.util.Log.d("Velo", message ?: "")
    }

    override fun connectSSHAgent(): Int = -1

    // ---------- Жизненный цикл ----------

    override fun onRevoke() {
        stopCore()
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(closeReceiver) }
            receiverRegistered = false
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
