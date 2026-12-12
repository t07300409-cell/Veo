package app.velo.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.velo.bg.VpnController
import app.velo.core.SettingsStore
import app.velo.core.VeloSettings
import kotlinx.coroutines.launch

private data class AppEntry(
    val label: String,
    val packageName: String,
    val icon: ImageBitmap?,
)

@Composable
fun AppsScreen(settings: VeloSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var search by rememberSaveable { mutableStateOf("") }
    val status by VpnController.status.collectAsState()

    val apps = remember { loadInstalledApps(context) }
    val filtered = remember(search) {
        if (search.isBlank()) apps
        else apps.filter {
            it.label.contains(search, ignoreCase = true) ||
                it.packageName.contains(search, ignoreCase = true)
        }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(16.dp))
                Text("Приложения и правила", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Категории маршрутизации и исключения для отдельных приложений",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))

                SectionCard {
                    Text("Категории", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    SwitchRow(
                        title = "YouTube и видеосервисы",
                        subtitle = "Прямое соединение с локальным обходом DPI (фрагментация TLS)",
                        checked = settings.youtubeEnabled,
                    ) { newValue ->
                        scope.launch {
                            SettingsStore.setCategories(context, newValue, settings.aiEnabled, settings.socialEnabled)
                            if (status == VpnController.Status.Started) VpnController.reload(context)
                        }
                    }
                    SwitchRow(
                        title = "Нейросети",
                        subtitle = "ChatGPT, Claude, Gemini и их API — через облачный мост",
                        checked = settings.aiEnabled,
                    ) { newValue ->
                        scope.launch {
                            SettingsStore.setCategories(context, settings.youtubeEnabled, newValue, settings.socialEnabled)
                            if (status == VpnController.Status.Started) VpnController.reload(context)
                        }
                    }
                    SwitchRow(
                        title = "Соцсети",
                        subtitle = "Instagram, Facebook, X/Twitter, TikTok, Discord, Reddit — через мост",
                        checked = settings.socialEnabled,
                    ) { newValue ->
                        scope.launch {
                            SettingsStore.setCategories(context, settings.youtubeEnabled, settings.aiEnabled, newValue)
                            if (status == VpnController.Status.Started) VpnController.reload(context)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }

        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("Исключённые приложения", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Эти приложения не попадают в защищённый туннель и работают напрямую — как без Velo (по умолчанию: банки, госуслуги, маркетплейсы, такси).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Поиск по названию") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (status == VpnController.Status.Started) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { VpnController.reload(context) }) {
                        Text("Применить изменения к активной защите")
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        items(filtered, key = { it.packageName }) { app ->
            val excluded = app.packageName in settings.excludedPackages
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                app.icon?.let {
                    Image(it, contentDescription = null, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.label, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        app.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Checkbox(
                    checked = excluded,
                    onCheckedChange = { checked ->
                        val newSet = if (checked) {
                            settings.excludedPackages + app.packageName
                        } else {
                            settings.excludedPackages - app.packageName
                        }
                        scope.launch {
                            SettingsStore.setExcludedPackages(context, newSet)
                            if (status == VpnController.Status.Started) VpnController.reload(context)
                        }
                    },
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                Text(
                    "Ничего не найдено",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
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
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun loadInstalledApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    return try {
        pm.getInstalledApplications(0)
            .filter { info ->
                (info.flags and ApplicationInfo.FLAG_SYSTEM == 0) ||
                    pm.getLaunchIntentForPackage(info.packageName) != null
            }
            .mapNotNull { info ->
                val label = runCatching {
                    pm.getApplicationLabel(info).toString()
                }.getOrDefault(info.packageName)
                val icon = runCatching {
                    (pm.getApplicationIcon(info) as? BitmapDrawable)?.bitmap?.asImageBitmap()
                }.getOrNull()
                AppEntry(label, info.packageName, icon)
            }
            .sortedBy { it.label.lowercase() }
    } catch (_: Exception) {
        emptyList()
    }
}
