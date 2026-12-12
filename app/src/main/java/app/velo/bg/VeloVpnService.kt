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
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Локальный VPN-сервис Velo. Стандартный VpnService используется ТОЛЬКО для
 * перехвата трафика внутри телефона: пакеты обрабатываются ядром sing-box
 * (libbox) локально — YouTube идёт напрямую с фрагментацией TLS, нейросети —
 * через собственный облачный мост пользователя. Внешнего VPN-сервера нет.
 *
 * Устойчивость запуска:
 *  - CommandServer создаётся заново при каждом запуске (после close() объект
 *    libbox переиспользовать нельзя — это было причиной отказа повторного старта);
 *  - Libbox.setup выполняется один раз на процесс (паттерн официального клиента);
 *  - конфиг валидируется ядром (Libbox.checkConfig) ДО запуска; если полный
 *    конфиг не прошёл проверку — стартует безопасный режим (без фрагментации
 *    TLS / ECH / QUIC-reject), приложение показывает предупреждение;
 *  - все ошибки пишутся в last_error.txt и показываются в приложении.
 */
class VeloVpnService : VpnService(), CommandServerHandler {

    companion object {
        const val ACTION_CLOSE = "app.velo.action.CLOSE"
        const val ACTION_RELOAD = "app.velo.action.RELOAD"
        private const val NOTIFICATION_ID = 1
        private const val CONFIG_FILE = "velo_config.json"
        private const val START_WATCHDOG_MS = 30_000L

        @Volatile
        private var libboxSetupCompleted = false
    }

    var fileDescriptor: ParcelFileDescriptor? = null

    private var commandServer: CommandServer? = null
    private var boxRunning = false
    private var receiverRegistered = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var watchdogJob: Job? = null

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
        VpnController.error.value = null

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
                setupLibboxOnce()
                DefaultNetworkMonitor.start(applicationContext)
                // Защита от «осиротевшего» экземпляра ядра: если предыдущий
                // CommandServer остался с запущенной коробкой, аккуратно
                // закрываем её (сначала closeService, затем close).
                commandServer?.let { previous ->
                    runCatching { previous.closeService() }
                    runCatching { previous.close() }
                    commandServer = null
                }
                val server = CommandServer(this@VeloVpnService, VeloPlatformInterface(this@VeloVpnService))
                server.start()
                commandServer = server
                reload()
                VpnController.status.value = VpnController.Status.Started
                startMonitor()
            } catch (t: Throwable) {
                fail(t)
            }
        }

        // Если ядро не поднялось за отведённое время — останавливаемся с диагнозом
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            delay(START_WATCHDOG_MS)
            if (VpnController.status.value == VpnController.Status.Starting) {
                fail(IllegalStateException("Ядро не ответило за ${START_WATCHDOG_MS / 1000} с — подробности на экране «Настройки → Диагностика»"))
            }
        }
    }

    /**
     * Генерация конфига из текущих настроек и правил + запуск/перезагрузка ядра.
     * Полный конфиг валидируется Libbox.checkConfig; при ошибке — безопасный
     * резервный конфиг (без TLS-фрагментации, ECH и QUIC-reject).
     */
    private suspend fun reload() {
        val settings = SettingsStore.current(applicationContext)
        val rules = RulesRepository.load(applicationContext)

        var config: String? = null
        var degraded = false
        var lastError: Throwable? = null

        try {
            val full = ConfigBuilder.build(applicationContext, settings, rules, safeMode = false)
            Libbox.checkConfig(full)
            config = full
        } catch (t: Throwable) {
            lastError = t
        }

        if (config == null) {
            try {
                val safe = ConfigBuilder.build(applicationContext, settings, rules, safeMode = true)
                Libbox.checkConfig(safe)
                config = safe
                degraded = true
            } catch (t: Throwable) {
                lastError = lastError ?: t
            }
        }

        if (config == null) {
            throw IllegalStateException(
                "Конфигурация не прошла проверку ядра: ${lastError?.message ?: "неизвестная ошибка"}",
                lastError,
            )
        }

        File(applicationContext.filesDir, CONFIG_FILE).writeText(config)

        val overrideOptions = OverrideOptions().apply {
            autoRedirect = false
            // Per-App Split Tunneling: исключённые приложения вообще не попадают в TUN
            excludePackage = VeloPlatformInterface.StringArray(
                (settings.excludedPackages - packageName).toSortedSet().iterator(),
            )
        }

        commandServer?.let { server ->
            server.startOrReloadService(config, overrideOptions)
            boxRunning = true
            VpnController.degradedMode.value = degraded
            watchdogJob?.cancel()
        } ?: throw IllegalStateException("CommandServer не инициализирован")
    }

    private fun stopCore() {
        if (VpnController.status.value == VpnController.Status.Stopped) {
            stopSelf()
            return
        }
        VpnController.status.value = VpnController.Status.Stopping
        monitorJob?.cancel()
        watchdogJob?.cancel()
        serviceScope.launch {
            runCatching { fileDescriptor?.close() }
            fileDescriptor = null
            commandServer?.let { server ->
                runCatching { server.closeService() }
                runCatching { server.close() }
            }
            commandServer = null
            boxRunning = false
            DefaultNetworkMonitor.stop(applicationContext)
            VpnController.resetTraffic()
            VpnController.degradedMode.value = false
            withContext(Dispatchers.Main) {
                VpnController.status.value = VpnController.Status.Stopped
                ServiceCompat.stopForeground(this@VeloVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun fail(t: Throwable) {
        appendErrorLog(t)
        VpnController.error.value = t.message ?: t.javaClass.simpleName
        runCatching { fileDescriptor?.close() }
        fileDescriptor = null
        commandServer?.let { server ->
            runCatching { server.closeService() }
            runCatching { server.close() }
        }
        commandServer = null
        boxRunning = false
        watchdogJob?.cancel()
        withContext(Dispatchers.Main) {
            VpnController.status.value = VpnController.Status.Stopped
            ServiceCompat.stopForeground(this@VeloVpnService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun appendErrorLog(t: Throwable) {
        runCatching {
            val sw = StringWriter()
            t.printStackTrace(PrintWriter(sw))
            File(filesDir, "last_error.txt").writeText(
                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                    .format(java.util.Date()) + "\n" + sw.toString(),
            )
        }
    }

    private fun setupLibboxOnce() {
        if (libboxSetupCompleted) return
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
        libboxSetupCompleted = true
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
        // /sys/class/net недоступен приложению на Android (SELinux) — используем
        // системный TrafficStats (суммарные счётчики устройства, включая туннель).
        return try {
            val rx = android.net.TrafficStats.getTotalRxBytes()
            val tx = android.net.TrafficStats.getTotalTxBytes()
            if (rx < 0 || tx < 0) 0L to 0L else rx to tx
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
        watchdogJob?.cancel()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(closeReceiver) }
            receiverRegistered = false
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
