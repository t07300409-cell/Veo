package app.velo

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.velo.bg.VpnController
import app.velo.core.SettingsStore
import app.velo.core.VeloSettings
import app.velo.ui.AppsScreen
import app.velo.ui.BridgeScreen
import app.velo.ui.HomeScreen
import app.velo.ui.SettingsScreen
import app.velo.ui.VeloTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val prepareLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                (application as VeloApp).applicationScope.launch {
                    VpnController.start(this@MainActivity)
                }
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val settings by SettingsStore.flow(this).collectAsState(initial = null)
            settings?.let { value ->
                VeloTheme(dynamicColors = value.dynamicColors) {
                    AppRoot(settings = value, onStartClicked = { requestAndStart() })
                }
            }
        }
        handleRequestStart(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRequestStart(intent)
    }

    private fun handleRequestStart(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_REQUEST_START, false) == true) {
            requestAndStart()
        }
    }

    private fun requestAndStart() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            (application as VeloApp).applicationScope.launch {
                VpnController.start(this@MainActivity)
            }
        } else {
            prepareLauncher.launch(prepareIntent)
        }
    }

    companion object {
        const val EXTRA_REQUEST_START = "request_start"
    }
}

/** Корневой контейнер с нижней навигацией (все подписи — на русском). */
@Composable
fun AppRoot(settings: VeloSettings, onStartClicked: () -> Unit) {
    var screen by rememberSaveable { mutableStateOf("home") }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = screen == "home",
                    onClick = { screen = "home" },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                    label = { Text("Главная") },
                )
                NavigationBarItem(
                    selected = screen == "bridge",
                    onClick = { screen = "bridge" },
                    icon = { Icon(Icons.Rounded.Cloud, contentDescription = null) },
                    label = { Text("Мост") },
                )
                NavigationBarItem(
                    selected = screen == "apps",
                    onClick = { screen = "apps" },
                    icon = { Icon(Icons.Rounded.Apps, contentDescription = null) },
                    label = { Text("Приложения") },
                )
                NavigationBarItem(
                    selected = screen == "settings",
                    onClick = { screen = "settings" },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text("Настройки") },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (screen) {
                "home" -> HomeScreen(
                    settings = settings,
                    onStart = onStartClicked,
                    onGoToBridge = { screen = "bridge" },
                )
                "bridge" -> BridgeScreen(settings)
                "apps" -> AppsScreen(settings)
                "settings" -> SettingsScreen(settings)
            }
        }
    }
}
