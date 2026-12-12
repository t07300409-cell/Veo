package app.velo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.velo.bg.VpnController
import app.velo.core.BridgeProvisioner
import app.velo.core.SettingsStore
import app.velo.core.VeloSettings
import kotlinx.coroutines.launch

@Composable
fun BridgeScreen(settings: VeloSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var token by rememberSaveable { mutableStateOf("") }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var customHost by rememberSaveable { mutableStateOf("") }
    var customUuid by rememberSaveable { mutableStateOf(settings.bridgeUuid) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var busy by rememberSaveable { mutableStateOf(false) }
    var stepIndex by rememberSaveable { mutableIntStateOf(-1) }
    var statusText by rememberSaveable { mutableStateOf<String?>(null) }
    var testing by rememberSaveable { mutableStateOf(false) }

    val stepTitles = listOf(
        "Проверка токена Cloudflare",
        "Поиск аккаунта",
        "Развёртывание Worker-ретранслятора",
        "Включение домена *.workers.dev",
        "Проверка связи",
    )

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Cloud,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.size(10.dp))
            Column {
                Text("Облачный мост", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Бесплатный ретранслятор для нейросетей и соцсетей",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))

        // Статус моста
        if (settings.bridgeConfigured) {
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                        Spacer(Modifier.size(8.dp))
                        Text("Мост настроен", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(settings.bridgeHost, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "ID пользователя: " + settings.bridgeUuid.take(8) + "…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !testing,
                            onClick = {
                                scope.launch {
                                    testing = true
                                    statusText = if (BridgeProvisioner.testBridge(settings.bridgeHost)) {
                                        "Мост работает, соединение установлено"
                                    } else {
                                        "Мост не отвечает — проверьте соединение или домен"
                                    }
                                    testing = false
                                }
                            },
                        ) {
                            if (testing) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.size(8.dp))
                            }
                            Text("Проверить связь")
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    SettingsStore.clearBridge(context)
                                    statusText = "Конфигурация моста удалена"
                                }
                            },
                        ) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = null, Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Отключить")
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        // Мастер подключения в 1 клик
        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "Подключение за 2 минуты",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Нужен бесплатный API-токен Cloudflare. Приложение само развернёт прокси на вашем аккаунте и сгенерирует конфиг — вводить или редактировать JSON вручную не требуется.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("API-токен Cloudflare") },
                    placeholder = { Text("eyJhbGciOi…") },
                    singleLine = true,
                    visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                            Icon(
                                if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))

                Button(
                    enabled = token.isNotBlank() && !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            statusText = null
                            val uuid = SettingsStore.newUuid()
                            val result = BridgeProvisioner.provision(context, token.trim(), uuid) { step, text ->
                                stepIndex = step.ordinal
                                statusText = text
                            }
                            result.onSuccess { host ->
                                SettingsStore.saveBridge(context, host, uuid, token.trim())
                                stepIndex = -1
                                statusText = "Готово! Мост развёрнут: $host — можно включать защиту"
                            }.onFailure { e ->
                                stepIndex = -1
                                statusText = "Не получилось: ${e.message}"
                            }
                            busy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.size(8.dp))
                    }
                    Text("Настроить автоматически")
                }

                if (busy || stepIndex >= 0) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { (stepIndex + 1).toFloat() / stepTitles.size },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        statusText ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                statusText?.let { text ->
                    if (!busy && stepIndex < 0) {
                        Spacer(Modifier.height(10.dp))
                        Text(text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // Пошаговая подсказка
        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Как взять токен бесплатно (2 минуты)", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                InstructionStep("1", "Откройте в браузере dash.cloudflare.com и войдите в аккаунт (регистрация бесплатна — только e-mail).")
                InstructionStep("2", "Нажмите на значок профиля справа вверху → «My Profile» → «API Tokens» → «Create Token».")
                InstructionStep("3", "Выберите шаблон «Edit Cloudflare Workers» и нажмите «Create Token» (он уже содержит нужные права: Workers Scripts — Edit и Account Settings — Read).")
                InstructionStep("4", "Скопируйте появившуюся длинную строку и вставьте её в поле «API-токен Cloudflare» выше, затем нажмите «Настроить автоматически».")
                Spacer(Modifier.height(8.dp))
                Text(
                    "Бесплатного тарифа хватает: 100 000 запросов в день. Токен хранится только на вашем телефоне и никуда не отправляется, кроме api.cloudflare.com.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Расширенный режим: готовый Worker
        TextButton(onClick = { showAdvanced = !showAdvanced }) {
            Text(if (showAdvanced) "Скрыть расширенные настройки" else "У меня уже есть готовый Worker…")
        }
        if (showAdvanced) {
            Card(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Готовая ссылка на Worker", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Если мост развёрнут вручную (скрипт velo-bridge-worker.js из проекта), укажите адрес и тот же UUID.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = customHost,
                        onValueChange = { customHost = it },
                        label = { Text("Адрес, например velo-bridge.xxx.workers.dev") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customUuid,
                        onValueChange = { customUuid = it },
                        label = { Text("UUID пользователя из Worker") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        enabled = customHost.isNotBlank() && customUuid.isNotBlank() && !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                statusText = "Проверка $customHost…"
                                val ok = BridgeProvisioner.testBridge(customHost.trim())
                                busy = false
                                if (ok) {
                                    SettingsStore.saveBridge(context, customHost, customUuid.trim(), "")
                                    statusText = "Готово! Мост сохранён: $customHost"
                                } else {
                                    statusText = "Worker не отвечает. Проверьте адрес и запущенный скрипт."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Сохранить и проверить")
                    }
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text(
            "Важно: домен *.workers.dev иногда блокируется операторами. Если мост не отвечает, разверните Worker на собственном домене в Cloudflare и укажите его в расширенных настройках.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (VpnController.status.value == VpnController.Status.Started) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { VpnController.reload(context) }) {
                Text("Применить изменения к активной защите")
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun InstructionStep(number: String, text: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Text(
            number,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.tertiary,
        )
        Spacer(Modifier.size(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
