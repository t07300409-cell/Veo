package app.velo.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import app.velo.core.KernelLog
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.content.Intent
import app.velo.bg.VpnController
import app.velo.core.RulesRepository
import app.velo.core.SettingsStore
import app.velo.core.VeloSettings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(settings: VeloSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val error by VpnController.error.collectAsState()
    val status by VpnController.status.collectAsState()
    var refreshing by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Text("Настройки", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))

        SectionCard {
            Text("Обход блокировок", fontWeight = FontWeight.SemiBold)
            SettingSwitch(
                title = "Encrypted Client Hello (ECH)",
                subtitle = "Шифрование SNI для облачного моста. По умолчанию выключено: если DNS не отдаст ECH-конфиг, соединение не установится. Включайте, только если мост работает и хочется дополнительной скрытности.",
                checked = settings.echEnabled,
            ) { newValue ->
                scope.launch {
                    SettingsStore.setEchEnabled(context, newValue)
                    if (status == VpnController.Status.Started) VpnController.reload(context)
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        SectionCard {
            Text("Внешний вид", fontWeight = FontWeight.SemiBold)
            SettingSwitch(
                title = "Цвета Material You",
                subtitle = "Динамическая палитра из обоев (Android 12+)",
                checked = settings.dynamicColors,
            ) { newValue ->
                scope.launch { SettingsStore.setDynamicColors(context, newValue) }
            }
        }

        Spacer(Modifier.height(16.dp))

        SectionCard {
            Text("Базы маршрутизации", fontWeight = FontWeight.SemiBold)
            SettingSwitch(
                title = "Обновлять ежедневно",
                subtitle = "Автоматически скачивать свежие списки доменов YouTube и нейросетей с GitHub",
                checked = settings.autoUpdateRules,
            ) { newValue ->
                scope.launch { SettingsStore.setAutoUpdateRules(context, newValue) }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (settings.rulesUpdatedAt > 0) {
                    "Последнее обновление: " +
                        SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("ru")).format(Date(settings.rulesUpdatedAt))
                } else {
                    "Списки ещё не обновлялись — используются встроенные"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                enabled = !refreshing,
                onClick = {
                    scope.launch {
                        refreshing = true
                        RulesRepository.refresh(context)
                        if (status == VpnController.Status.Started) VpnController.reload(context)
                        refreshing = false
                    }
                },
            ) {
                Text("Обновить сейчас")
            }
        }

        Spacer(Modifier.height(16.dp))

        SectionCard {
            Text("Диагностика", fontWeight = FontWeight.SemiBold)
            Text(
                text = error ?: "Ошибок нет",
                style = MaterialTheme.typography.bodySmall,
                color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (error != null) {
                val clipboard = LocalClipboardManager.current
                TextButton(onClick = { clipboard.setText(AnnotatedString(error ?: "")) }) {
                    Text("Скопировать")
                }
                TextButton(onClick = { VpnController.error.value = null }) {
                    Text("Очистить")
                }
            }
            // Журнал ядра sing-box (живой) + краш-отчёт приложения
            val kernelLog = remember { KernelLog.snapshot() }
            val crashReport = remember {
                runCatching {
                    File(context.filesDir, "crash_report.txt").takeIf { it.exists() }?.readText()
                }.getOrNull()
            }
            val fullLog = buildString {
                append("=== Журнал ядра sing-box ===\n")
                append(kernelLog.ifBlank { "(пуст — включите защиту и повторите) " })
                crashReport?.let {
                    append("\n\n=== Крах приложения ===\n")
                    append(it.takeLast(1500))
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                kernelLog.takeLast(1200).ifBlank { "Журнал ядра пуст — включите защиту и вернитесь сюда." },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row {
                val clipboard2 = LocalClipboardManager.current
                TextButton(onClick = { clipboard2.setText(AnnotatedString(fullLog)) }) {
                    Text("Скопировать всё")
                }
                val shareIntent = remember {
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Velo diagnostics")
                        putExtra(Intent.EXTRA_TEXT, fullLog)
                    }
                }
                TextButton(onClick = {
                    context.startActivity(Intent.createChooser(shareIntent, "Отправить логи"))
                }) {
                    Text("Поделиться")
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        SectionCard {
            Text("Как работает Velo", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Velo использует системный VPN-интерфейс Android только локально: весь трафик обрабатывается ядром sing-box на самом телефоне. " +
                    "YouTube и видеосервисы идут напрямую через вашего оператора, но TLS-соединения нарезаются на части (фрагментация ClientHello), " +
                    "поэтому DPI-оборудование провайдера не распознаёт и не замедляет видеопоток.\n\n" +
                    "Нейросети и заблокированные по гео-IP ресурсы направляются через ваш собственный бесплатный ретранслятор на Cloudflare Workers " +
                    "(протокол VLESS поверх WebSocket). Внешнего VPN-сервера и аренды VPS не требуется.\n\n" +
                    "Российские приложения и сайты идут напрямую, а добавленные в исключения приложения вообще не проходят через туннель.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Версия ${app.velo.BuildConfig.VERSION_NAME} · ядро sing-box (libbox) 1.14.7 · лицензия GPL-3.0",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .padding(vertical = 8.dp)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.padding(4.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
