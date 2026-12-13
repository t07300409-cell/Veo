package app.velo.bg

import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import app.velo.core.ConfigBuilder
import app.velo.core.RulesRepository
import app.velo.core.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Единое состояние Velo для UI, плитки и уведомления. */
object VpnController {

    enum class Status { Stopped, Starting, Started, Stopping }

    val status = MutableStateFlow(Status.Stopped)
    val error = MutableStateFlow<String?>(null)

    /** true — ядро работает в безопасном резервном режиме (без DPI-обхода/ECH). */
    val degradedMode = MutableStateFlow(false)

    /** Скорость, байт/с (рассчитывается сервисом по счётчикам TUN). */
    val downlinkSpeed = MutableStateFlow(0L)
    val uplinkSpeed = MutableStateFlow(0L)
    val totalDown = MutableStateFlow(0L)
    val totalUp = MutableStateFlow(0L)

    /** Задержка (мс) до YouTube и до облачного моста; null — нет связи. */
    val youtubePing = MutableStateFlow<Long?>(null)
    val bridgePing = MutableStateFlow<Long?>(null)

    fun resetTraffic() {
        downlinkSpeed.value = 0
        uplinkSpeed.value = 0
        totalDown.value = 0
        totalUp.value = 0
    }

    fun isVpnPrepared(context: Context): Boolean = VpnService.prepare(context) == null

    /**
     * Запуск защиты. Возвращает false, если нужно сначала получить согласие
     * пользователя на VPN (VpnService.prepare).
     */
    suspend fun start(context: Context): Boolean {
        val app = context.applicationContext
        when (status.value) {
            Status.Started, Status.Starting -> return true
            Status.Stopping -> return false
            Status.Stopped -> Unit
        }
        if (VpnService.prepare(app) != null) return false

        error.value = null
        status.value = Status.Starting

        try {
            withContext(Dispatchers.IO) {
                val settings = SettingsStore.current(app)
                // Используем кэш правил/встроенные списки — старт мгновенный;
                // сетевое обновление баз выполняется отдельно (фон/воркер)
                val rules = RulesRepository.load(app)
                val config = ConfigBuilder.build(app, settings, rules)
                File(app.filesDir, "velo_config.json").writeText(config)
            }
        } catch (t: Throwable) {
            error.value = t.message ?: t.javaClass.simpleName
            status.value = Status.Stopped
            return false
        }

        ContextCompat.startForegroundService(app, Intent(app, VeloVpnService::class.java))
        return true
    }

    /** Статусы и трафик приходят из ядра (CommandClient, раз в секунду). */
    fun applyStatus(downlink: Long, uplink: Long, totalDown: Long, totalUp: Long) {
        downlinkSpeed.value = downlink
        uplinkSpeed.value = uplink
        if (totalDown >= 0) this.totalDown.value = totalDown
        if (totalUp >= 0) this.totalUp.value = totalUp
    }

    fun stop(context: Context) {
        context.sendBroadcast(
            Intent(VeloVpnService.ACTION_CLOSE).setPackage(context.packageName),
        )
    }

    /** Перегенерировать конфигурацию без остановки защиты (после смены правил). */
    fun reload(context: Context) {
        context.sendBroadcast(
            Intent(VeloVpnService.ACTION_RELOAD).setPackage(context.packageName),
        )
    }
}
