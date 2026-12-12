package app.velo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.velo.bg.VpnController
import app.velo.core.PingTester
import app.velo.core.VeloSettings
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    settings: VeloSettings,
    onStart: () -> Unit,
    onGoToBridge: () -> Unit,
) {
    val context = LocalContext.current
    val status by VpnController.status.collectAsState()
    val error by VpnController.error.collectAsState()
    val degraded by VpnController.degradedMode.collectAsState()
    val clipboard = LocalClipboardManager.current
    val downlink by VpnController.downlinkSpeed.collectAsState()
    val uplink by VpnController.uplinkSpeed.collectAsState()
    val totalDown by VpnController.totalDown.collectAsState()
    val totalUp by VpnController.totalUp.collectAsState()
    val youtubePing by VpnController.youtubePing.collectAsState()
    val bridgePing by VpnController.bridgePing.collectAsState()

    val currentSettings by rememberUpdatedState(settings)
    val running = status == VpnController.Status.Started || status == VpnController.Status.Starting

    // Живая проверка задержки каждые 10 секунд
    LaunchedEffect(Unit) {
        while (true) {
            VpnController.youtubePing.value = PingTester.tcpPing("www.youtube.com")
            if (currentSettings.bridgeConfigured) {
                VpnController.bridgePing.value = PingTester.tcpPing(currentSettings.bridgeHost)
            } else {
                VpnController.bridgePing.value = null
            }
            delay(10_000)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        // Шапка: логотип и название
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VeloLogo()
            Spacer(Modifier.size(12.dp))
            Column {
                Text("Velo", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Text(
                    "быстрый доступ без VPN-сервера",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            StatusBadge(active = running, text = if (running) "Включено" else "Выключено")
        }

        Spacer(Modifier.height(20.dp))

        // Большая кнопка запуска/остановки
        PowerButton(
            active = running,
            busy = status == VpnController.Status.Starting || status == VpnController.Status.Stopping,
            onClick = {
                if (running) {
                    VpnController.stop(context)
                } else {
                    onStart()
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (status) {
                VpnController.Status.Started -> "Защита включена — нажмите, чтобы остановить"
                VpnController.Status.Starting -> "Запуск ядра…"
                VpnController.Status.Stopping -> "Остановка…"
                VpnController.Status.Stopped -> "Нажмите, чтобы включить защиту"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(20.dp))

        // Скорость трафика
        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                SpeedStat("down", downlink)
                SpeedStat("up", uplink)
            }
            Text(
                "Всего: ↓ ${app.velo.core.SpeedFormat.bytes(totalDown)} · ↑ ${app.velo.core.SpeedFormat.bytes(totalUp)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(16.dp))

        // Индикаторы статуса с проверкой задержки
        StatusCard(
            title = "YouTube (локальный DPI-обход)",
            subtitle = if (degraded) "Безопасный режим — без фрагментации" else "Прямое соединение + фрагментация TLS",
            ping = youtubePing,
            accent = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(12.dp))
        StatusCard(
            title = "Нейросети (облачный мост)",
            subtitle = currentSettings.bridgeHost.ifBlank { "Мост не настроен" },
            ping = bridgePing,
            accent = MaterialTheme.colorScheme.tertiary,
        )

        if (degraded) {
            Spacer(Modifier.height(12.dp))
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xFFFFF7E0),
                ),
            ) {
                Text(
                    "Ядро запущено в безопасном резервном режиме: фрагментация TLS и ECH временно отключены, потому что полный конфиг не прошёл проверку. Причина — в «Настройки → Диагностика».",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        if (!currentSettings.bridgeConfigured) {
            Spacer(Modifier.height(16.dp))
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            "Для ChatGPT, Claude и Gemini нужен мост",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Вставьте бесплатный API-токен Cloudflare — приложение само развернёт ретранслятор за 2 минуты.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onGoToBridge) {
                        Text("Настроить мост")
                    }
                }
            }
        }

        error?.let { message ->
            Spacer(Modifier.height(16.dp))
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null)
                        Spacer(Modifier.size(8.dp))
                        Text("Ошибка", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(message, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Row {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(message))
                        }) {
                            Text("Скопировать")
                        }
                        TextButton(onClick = { VpnController.error.value = null }) {
                            Text("Закрыть")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Box(Modifier.height(4.dp))
    }
}
