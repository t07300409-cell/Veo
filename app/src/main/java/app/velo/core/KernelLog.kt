package app.velo.core

import android.content.Context
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.OutboundGroupItemIterator
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringIterator
import java.io.File

/**
 * Захват живого журнала ядра sing-box (тот же механизм, что экран логов
 * официального клиента) через внутренний CommandClient.
 *
 * Журнал пишется в кольцевой буфер и файл kernel_log.txt — его показывает
 * экран «Настройки → Диагностика», по нему видна ТОЧНАЯ причина любого
 * отказа запуска ядра (строка FATAL …).
 */
object KernelLog {

    private const val MAX_LINES = 500

    private val lines = ArrayDeque<String>()
    private var logFile: File? = null
    private var pendingSaves = 0

    @Synchronized
    fun reset(context: Context) {
        lines.clear()
        logFile = File(context.filesDir, "kernel_log.txt")
        runCatching { logFile?.delete() }
    }

    @Synchronized
    fun append(level: Int, message: String) {
        val line = "[L$level] $message"
        lines.addLast(line)
        while (lines.size > MAX_LINES) lines.removeFirst()
        // Дозапись в файл пакетами, чтобы не убивать диск на каждом сообщении
        if (++pendingSaves >= 5) {
            pendingSaves = 0
            runCatching { logFile?.writeText(snapshot()) }
        }
    }

    @Synchronized
    fun clear() {
        lines.clear()
        runCatching { logFile?.delete() }
    }

    @Synchronized
    fun snapshot(): String = lines.joinToString("\n")

    @Synchronized
    fun flush() {
        runCatching { logFile?.writeText(snapshot()) }
    }
}

/**
 * Обработчик CommandClient: принимает строки лога ядра и статусы трафика
 * (скорость и суммарные счётчики считает само ядро — надёжнее sysfs).
 */
class KernelLogClient : CommandClientHandler {

    override fun writeLogs(iterator: LogIterator?) {
        iterator ?: return
        try {
            while (iterator.hasNext()) {
                val entry = iterator.next()
                KernelLog.append(entry.level, entry.message)
            }
        } catch (_: Exception) {
        }
    }

    override fun writeStatus(status: StatusMessage?) {
        status ?: return
        try {
            app.velo.bg.VpnController.applyStatus(
                downlink = status.downlink,
                uplink = status.uplink,
                totalDown = status.downlinkTotal,
                totalUp = status.uplinkTotal,
            )
        } catch (_: Exception) {
        }
    }

    override fun connected() {}
    override fun disconnected(message: String?) {
        message?.let { KernelLog.append(3, "command client: отключено: $it") }
    }
    override fun clearLogs() = KernelLog.clear()
    override fun setDefaultLogLevel(level: Int) {}
    override fun initializeClashMode(groups: StringIterator?, current: String?) {}
    override fun updateClashMode(value: String?) {}
    override fun writeGroups(groups: OutboundGroupIterator?) {}
    override fun writeOutbounds(items: OutboundGroupItemIterator?) {}
    override fun writeConnectionEvents(events: ConnectionEvents?) {}
}

/** Создание подключённого клиента логов (вызывается сервисом после старта сервера). */
fun newKernelLogClient(): CommandClient {
    val options = CommandClientOptions().apply {
        addCommand(Libbox.CommandLog)
        addCommand(Libbox.CommandStatus)
        statusInterval = 1000
    }
    return Libbox.newCommandClient(KernelLogClient(), options)
}
