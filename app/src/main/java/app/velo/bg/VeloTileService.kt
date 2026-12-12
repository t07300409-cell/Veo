package app.velo.bg

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.velo.MainActivity
import app.velo.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Плитка быстрых настроек: включение/выключение Velo одним касанием. */
class VeloTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        when (VpnController.status.value) {
            VpnController.Status.Started,
            VpnController.Status.Starting,
            -> VpnController.stop(applicationContext)

            VpnController.Status.Stopped -> {
                if (VpnController.isVpnPrepared(applicationContext)) {
                    CoroutineScope(Dispatchers.IO).launch {
                        VpnController.start(applicationContext)
                    }
                } else {
                    // Открываем приложение — оно запросит разрешение на VPN
                    launchMainActivity()
                }
            }

            VpnController.Status.Stopping -> Unit
        }
        updateTile()
    }

    private fun launchMainActivity() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val active = VpnController.status.value == VpnController.Status.Started ||
            VpnController.status.value == VpnController.Status.Starting
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.subtitle = if (active) "Защита включена" else "Выключено"
        tile.updateTile()
    }
}
