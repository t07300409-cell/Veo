package app.velo.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/** Проверка доступности через измерение времени TCP-соединения (аналог пинга). */
object PingTester {

    suspend fun tcpPing(host: String, port: Int = 443, timeoutMs: Int = 3500): Long? =
        withContext(Dispatchers.IO) {
            try {
                val socket = Socket()
                val started = System.nanoTime()
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                val elapsed = (System.nanoTime() - started) / 1_000_000
                socket.close()
                elapsed
            } catch (_: Exception) {
                null
            }
        }
}
